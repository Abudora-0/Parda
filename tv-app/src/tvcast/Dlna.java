package tvcast;

import android.content.Context;
import android.media.AudioManager;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A DLNA media renderer, so that "cast to device" in other apps can send videos, photos and music
 * here without Parda on the sending side. It only runs while the app is on screen.
 */
final class Dlna {
    static final int HTTP_PORT = 47802;

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String GROUP = "239.255.255.250";
    private static final int SSDP_PORT = 1900;
    private static final int MAX_BODY = 64 * 1024;

    private static final String DEVICE = "urn:schemas-upnp-org:device:MediaRenderer:1";
    private static final String TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1";
    private static final String RENDERING = "urn:schemas-upnp-org:service:RenderingControl:1";
    private static final String CONNECTION = "urn:schemas-upnp-org:service:ConnectionManager:1";

    private static final String SINK = "http-get:*:video/mp4:*,http-get:*:video/x-matroska:*,"
            + "http-get:*:video/webm:*,http-get:*:video/mpeg:*,http-get:*:video/3gpp:*,"
            + "http-get:*:video/quicktime:*,http-get:*:audio/mpeg:*,http-get:*:audio/mp4:*,"
            + "http-get:*:audio/aac:*,http-get:*:audio/flac:*,http-get:*:audio/wav:*,http-get:*:audio/ogg:*,"
            + "http-get:*:image/jpeg:*,http-get:*:image/png:*,http-get:*:image/gif:*";

    // One action per line: name, then its arguments as direction, name and state variable.
    private static final String[] TRANSPORT_ACTIONS = {
        "SetAVTransportURI <InstanceID:InstanceId <CurrentURI:AVTransportURI <CurrentURIMetaData:AVTransportURIMetaData",
        "Play <InstanceID:InstanceId <Speed:TransportPlaySpeed",
        "Pause <InstanceID:InstanceId",
        "Stop <InstanceID:InstanceId",
        "Seek <InstanceID:InstanceId <Unit:SeekMode <Target:SeekTarget",
        "GetTransportInfo <InstanceID:InstanceId >CurrentTransportState:TransportState"
                + " >CurrentTransportStatus:TransportStatus >CurrentSpeed:TransportPlaySpeed",
        "GetPositionInfo <InstanceID:InstanceId >Track:CurrentTrack >TrackDuration:CurrentTrackDuration"
                + " >TrackMetaData:CurrentTrackMetaData >TrackURI:CurrentTrackURI >RelTime:RelativeTimePosition"
                + " >AbsTime:AbsoluteTimePosition >RelCount:RelativeCounterPosition >AbsCount:AbsoluteCounterPosition",
        "GetMediaInfo <InstanceID:InstanceId >NrTracks:NumberOfTracks >MediaDuration:CurrentMediaDuration"
                + " >CurrentURI:AVTransportURI >CurrentURIMetaData:AVTransportURIMetaData >NextURI:NextAVTransportURI"
                + " >NextURIMetaData:NextAVTransportURIMetaData >PlayMedium:PlaybackStorageMedium"
                + " >RecordMedium:RecordStorageMedium >WriteStatus:RecordMediumWriteStatus",
        "GetTransportSettings <InstanceID:InstanceId >PlayMode:CurrentPlayMode >RecQualityMode:CurrentRecordQualityMode",
        "GetDeviceCapabilities <InstanceID:InstanceId >PlayMedia:PossiblePlaybackStorageMedia"
                + " >RecMedia:PossibleRecordStorageMedia >RecQualityModes:PossibleRecordQualityModes",
    };
    private static final String[] RENDERING_ACTIONS = {
        "GetVolume <InstanceID:InstanceId <Channel:Channel >CurrentVolume:Volume",
        "SetVolume <InstanceID:InstanceId <Channel:Channel <DesiredVolume:Volume",
        "GetMute <InstanceID:InstanceId <Channel:Channel >CurrentMute:Mute",
        "SetMute <InstanceID:InstanceId <Channel:Channel <DesiredMute:Mute",
    };
    private static final String[] CONNECTION_ACTIONS = {
        "GetProtocolInfo >Source:SourceProtocolInfo >Sink:SinkProtocolInfo",
        "GetCurrentConnectionIDs >ConnectionIDs:CurrentConnectionIDs",
        "GetCurrentConnectionInfo <ConnectionID:ConnectionID >RcsID:RcsID >AVTransportID:AVTransportID"
                + " >ProtocolInfo:ProtocolInfo >PeerConnectionManager:ConnectionManager"
                + " >PeerConnectionID:ConnectionID >Direction:Direction >Status:ConnectionStatus",
    };

    private static final class Subscriber {
        URL callback;
        String service;
        int sequence;
    }

    private final Context context;
    private final Player player;
    private final String name;
    private final String uuid;
    private final String address;
    private final Map<String, Subscriber> subscribers = new ConcurrentHashMap<String, Subscriber>();
    private final ExecutorService events = Executors.newSingleThreadExecutor();
    private MulticastSocket ssdp;
    private ServerSocket http;
    private boolean stopped;

    Dlna(Context context, Player player, String name, String id, String address) {
        this.context = context;
        this.player = player;
        this.name = "Parda " + name;
        this.uuid = "uuid:" + UUID.nameUUIDFromBytes(id.getBytes(UTF8));
        this.address = address;
    }

    void start() {
        new Thread() {
            @Override
            public void run() {
                try {
                    if (open()) answerSearches();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }.start();
    }

    private synchronized boolean open() throws IOException {
        if (stopped) return false;
        http = new ServerSocket();
        http.setReuseAddress(true);
        http.bind(new InetSocketAddress(HTTP_PORT));
        ssdp = new MulticastSocket(null);
        ssdp.setReuseAddress(true);
        ssdp.bind(new InetSocketAddress(SSDP_PORT));
        NetworkInterface network = NetworkInterface.getByInetAddress(InetAddress.getByName(address));
        ssdp.joinGroup(new InetSocketAddress(GROUP, SSDP_PORT), network);
        ssdp.setNetworkInterface(network);
        new Thread() {
            @Override
            public void run() {
                accept();
            }
        }.start();
        announce("ssdp:alive");
        return true;
    }

    void stop() {
        // Sockets may not be used on the main thread.
        new Thread() {
            @Override
            public void run() {
                close();
            }
        }.start();
    }

    private synchronized void close() {
        stopped = true;
        events.shutdownNow();
        if (ssdp != null) {
            announce("ssdp:byebye");
            ssdp.close();
        }
        try {
            if (http != null) http.close();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /** Tells subscribed controllers that playback changed. */
    void stateChanged(String state) {
        publish(TRANSPORT, "AVT", "<TransportState val=\"" + state + "\"/>");
    }

    // Discovery

    private String[] targets() {
        return new String[] {"upnp:rootdevice", uuid, DEVICE, TRANSPORT, RENDERING, CONNECTION};
    }

    private String usn(String target) {
        return target.equals(uuid) ? uuid : uuid + "::" + target;
    }

    private String location() {
        return "http://" + address + ":" + HTTP_PORT + "/device.xml";
    }

    private void announce(String what) {
        try {
            for (String target : targets()) {
                send("NOTIFY * HTTP/1.1\r\nHOST: " + GROUP + ":" + SSDP_PORT + "\r\nCACHE-CONTROL: max-age=1800\r\n"
                        + "LOCATION: " + location() + "\r\nNT: " + target + "\r\nNTS: " + what
                        + "\r\nSERVER: Android UPnP/1.0 Parda/1.2\r\nUSN: " + usn(target) + "\r\n\r\n",
                        new InetSocketAddress(GROUP, SSDP_PORT));
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void send(String message, SocketAddress to) throws IOException {
        byte[] data = message.getBytes(UTF8);
        ssdp.send(new DatagramPacket(data, data.length, to));
    }

    private void answerSearches() {
        byte[] buffer = new byte[1500];
        try {
            while (true) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                ssdp.receive(packet);
                String request = new String(buffer, 0, packet.getLength(), UTF8);
                if (!request.startsWith("M-SEARCH")) continue;
                Matcher st = Pattern.compile("(?im)^ST:\\s*(\\S+)").matcher(request);
                if (!st.find()) continue;
                String wanted = st.group(1);
                for (String target : targets()) {
                    if (!wanted.equals("ssdp:all") && !wanted.equals(target)) continue;
                    send("HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nEXT:\r\nLOCATION: " + location()
                            + "\r\nSERVER: Android UPnP/1.0 Parda/1.2\r\nST: " + target + "\r\nUSN: "
                            + usn(target) + "\r\n\r\n", packet.getSocketAddress());
                }
            }
        } catch (IOException e) {
            // closed by stop()
        }
    }

    // HTTP

    private void accept() {
        try {
            while (true) {
                final Socket socket = http.accept();
                new Thread() {
                    @Override
                    public void run() {
                        serve(socket);
                    }
                }.start();
            }
        } catch (IOException e) {
            // closed by stop()
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1 && c != '\n') {
            if (c != '\r') line.write(c);
            if (line.size() > 4096) throw new IOException("header too long");
        }
        return new String(line.toByteArray(), UTF8);
    }

    private void serve(Socket socket) {
        try {
            socket.setSoTimeout(10000);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            String[] request = readLine(in).split(" ");
            if (request.length < 2) return;
            Map<String, String> headers = new HashMap<String, String>();
            for (String line = readLine(in); line.length() > 0; line = readLine(in)) {
                int colon = line.indexOf(':');
                if (colon < 0 || headers.size() > 50) continue;
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.US), line.substring(colon + 1).trim());
            }
            int length = headers.containsKey("content-length") ? Integer.parseInt(headers.get("content-length")) : 0;
            if (length < 0 || length > MAX_BODY) return;
            byte[] body = new byte[length];
            for (int read = 0; read < length; ) {
                int got = in.read(body, read, length - read);
                if (got < 0) return;
                read += got;
            }
            handle(socket, request[0], request[1], headers, new String(body, UTF8));
        } catch (IOException e) {
            // the client left
        } catch (NumberFormatException e) {
            e.printStackTrace();
        } finally {
            try {
                socket.close();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    private static void reply(Socket socket, String status, String extra, String body) throws IOException {
        byte[] data = body.getBytes(UTF8);
        String head = "HTTP/1.1 " + status + "\r\nContent-Type: text/xml; charset=\"utf-8\"\r\nContent-Length: "
                + data.length + "\r\n" + extra + "Connection: close\r\n\r\n";
        OutputStream out = socket.getOutputStream();
        out.write(head.getBytes(UTF8));
        out.write(data);
        out.flush();
    }

    private void handle(Socket socket, String method, String path, Map<String, String> headers, String body)
            throws IOException {
        if (method.equals("GET") || method.equals("HEAD")) {
            String document = path.equals("/device.xml") ? deviceXml()
                    : path.equals("/avt.xml") ? serviceXml(TRANSPORT_ACTIONS)
                    : path.equals("/rc.xml") ? serviceXml(RENDERING_ACTIONS)
                    : path.equals("/cm.xml") ? serviceXml(CONNECTION_ACTIONS)
                    : null;
            if (document == null) reply(socket, "404 Not Found", "", "");
            else reply(socket, "200 OK", "", document);
        } else if (method.equals("POST")) {
            control(socket, headers.get("soapaction"), body);
        } else if (method.equals("SUBSCRIBE")) {
            subscribe(socket, path, headers);
        } else if (method.equals("UNSUBSCRIBE")) {
            if (headers.containsKey("sid")) subscribers.remove(headers.get("sid"));
            reply(socket, "200 OK", "", "");
        } else {
            reply(socket, "405 Method Not Allowed", "", "");
        }
    }

    // Descriptions

    private static String service(String type, String id, String file) {
        return "<service><serviceType>" + type + "</serviceType><serviceId>urn:upnp-org:serviceId:" + id
                + "</serviceId><SCPDURL>/" + file + ".xml</SCPDURL><controlURL>/ctl/" + file
                + "</controlURL><eventSubURL>/evt/" + file + "</eventSubURL></service>";
    }

    private String deviceXml() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<root xmlns=\"urn:schemas-upnp-org:device-1-0\" xmlns:dlna=\"urn:schemas-dlna-org:device-1-0\">"
                + "<specVersion><major>1</major><minor>0</minor></specVersion><device>"
                + "<deviceType>" + DEVICE + "</deviceType><friendlyName>" + escape(name) + "</friendlyName>"
                + "<manufacturer>Parda</manufacturer><modelName>Parda TV</modelName><modelNumber>1.2</modelNumber>"
                + "<UDN>" + uuid + "</UDN><dlna:X_DLNADOC>DMR-1.50</dlna:X_DLNADOC><serviceList>"
                + service(TRANSPORT, "AVTransport", "avt")
                + service(RENDERING, "RenderingControl", "rc")
                + service(CONNECTION, "ConnectionManager", "cm")
                + "</serviceList></device></root>";
    }

    private static String serviceXml(String[] actions) {
        StringBuilder list = new StringBuilder();
        Map<String, Boolean> variables = new java.util.LinkedHashMap<String, Boolean>();
        for (String action : actions) {
            String[] parts = action.split(" ");
            list.append("<action><name>").append(parts[0]).append("</name><argumentList>");
            for (int i = 1; i < parts.length; i++) {
                String[] argument = parts[i].substring(1).split(":");
                String variable = argument[1].equals("InstanceId") ? "A_ARG_TYPE_InstanceID" : argument[1];
                variables.put(variable, true);
                list.append("<argument><name>").append(argument[0]).append("</name><direction>")
                        .append(parts[i].charAt(0) == '<' ? "in" : "out")
                        .append("</direction><relatedStateVariable>").append(variable)
                        .append("</relatedStateVariable></argument>");
            }
            list.append("</argumentList></action>");
        }
        StringBuilder state = new StringBuilder("<stateVariable sendEvents=\"yes\"><name>LastChange</name>"
                + "<dataType>string</dataType></stateVariable>");
        for (String variable : variables.keySet()) {
            String type = variable.equals("Volume") ? "ui2" : variable.equals("Mute") ? "boolean"
                    : variable.endsWith("InstanceID") || variable.endsWith("Track") || variable.endsWith("Tracks") ? "ui4"
                    : variable.endsWith("CounterPosition") || variable.endsWith("ID") ? "i4" : "string";
            state.append("<stateVariable sendEvents=\"no\"><name>").append(variable).append("</name><dataType>")
                    .append(type).append("</dataType></stateVariable>");
        }
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><scpd xmlns=\"urn:schemas-upnp-org:service-1-0\">"
                + "<specVersion><major>1</major><minor>0</minor></specVersion><actionList>" + list
                + "</actionList><serviceStateTable>" + state + "</serviceStateTable></scpd>";
    }

    // Control

    private static String argument(String body, String name) {
        Matcher m = Pattern.compile("<(?:\\w+:)?" + name + "(?:\\s[^>]*)?>(.*?)</(?:\\w+:)?" + name + ">",
                Pattern.DOTALL).matcher(body);
        return m.find() ? unescape(m.group(1)) : "";
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String unescape(String text) {
        if (text.startsWith("<![CDATA[") && text.endsWith("]]>")) return text.substring(9, text.length() - 3);
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&amp;", "&");
    }

    private static String clock(int ms) {
        int s = Math.max(0, ms) / 1000;
        return String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    private static int milliseconds(String clock) {
        double total = 0;
        for (String part : clock.split(":")) total = total * 60 + Double.parseDouble(part);
        return (int) (total * 1000);
    }

    private static final class Refused extends Exception {
        final int code;

        Refused(int code, String reason) {
            super(reason);
            this.code = code;
        }
    }

    private void control(Socket socket, String soapAction, String body) throws IOException {
        if (soapAction == null || soapAction.indexOf('#') < 0) {
            reply(socket, "400 Bad Request", "", "");
            return;
        }
        String[] parts = soapAction.replace("\"", "").split("#", 2);
        String service = parts[0], action = parts[1].replaceAll("\\W", "");
        String envelope = "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope "
                + "xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>";
        try {
            Map<String, String> out = perform(action, body);
            StringBuilder result = new StringBuilder(envelope)
                    .append("<u:").append(action).append("Response xmlns:u=\"").append(escape(service)).append("\">");
            for (Map.Entry<String, String> value : out.entrySet()) {
                result.append('<').append(value.getKey()).append('>').append(escape(value.getValue()))
                        .append("</").append(value.getKey()).append('>');
            }
            result.append("</u:").append(action).append("Response></s:Body></s:Envelope>");
            reply(socket, "200 OK", "EXT:\r\n", result.toString());
        } catch (Refused e) {
            reply(socket, "500 Internal Server Error", "EXT:\r\n", envelope
                    + "<s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>"
                    + "<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>" + e.code
                    + "</errorCode><errorDescription>" + escape(e.getMessage())
                    + "</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>");
        }
    }

    private Map<String, String> perform(String action, String body) throws Refused {
        Map<String, String> out = new java.util.LinkedHashMap<String, String>();
        AudioManager sound = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        int loudest = sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        if (action.equals("SetAVTransportURI")) {
            String url = argument(body, "CurrentURI");
            // Anything else, such as file or content addresses, would read the TV's own storage.
            if (!url.startsWith("http://") && !url.startsWith("https://")) throw new Refused(716, "Not a web address");
            if (!player.load(url, argument(body, "CurrentURIMetaData"))) throw new Refused(701, "The TV is busy");
        } else if (action.equals("Play")) {
            player.play();
        } else if (action.equals("Pause")) {
            player.pause();
        } else if (action.equals("Stop")) {
            player.stop();
        } else if (action.equals("Seek")) {
            if (!argument(body, "Unit").endsWith("TIME")) throw new Refused(710, "Seek mode not supported");
            try {
                player.seek(milliseconds(argument(body, "Target")));
            } catch (NumberFormatException e) {
                throw new Refused(711, "Bad seek target");
            }
        } else if (action.equals("GetTransportInfo")) {
            out.put("CurrentTransportState", player.state());
            out.put("CurrentTransportStatus", "OK");
            out.put("CurrentSpeed", "1");
        } else if (action.equals("GetPositionInfo")) {
            out.put("Track", player.url().length() > 0 ? "1" : "0");
            out.put("TrackDuration", clock(player.duration()));
            out.put("TrackMetaData", player.metadata());
            out.put("TrackURI", player.url());
            out.put("RelTime", clock(player.position()));
            out.put("AbsTime", clock(player.position()));
            out.put("RelCount", "2147483647");
            out.put("AbsCount", "2147483647");
        } else if (action.equals("GetMediaInfo")) {
            out.put("NrTracks", player.url().length() > 0 ? "1" : "0");
            out.put("MediaDuration", clock(player.duration()));
            out.put("CurrentURI", player.url());
            out.put("CurrentURIMetaData", player.metadata());
            out.put("NextURI", "");
            out.put("NextURIMetaData", "");
            out.put("PlayMedium", "NETWORK");
            out.put("RecordMedium", "NOT_IMPLEMENTED");
            out.put("WriteStatus", "NOT_IMPLEMENTED");
        } else if (action.equals("GetTransportSettings")) {
            out.put("PlayMode", "NORMAL");
            out.put("RecQualityMode", "NOT_IMPLEMENTED");
        } else if (action.equals("GetDeviceCapabilities")) {
            out.put("PlayMedia", "NETWORK");
            out.put("RecMedia", "NOT_IMPLEMENTED");
            out.put("RecQualityModes", "NOT_IMPLEMENTED");
        } else if (action.equals("GetVolume")) {
            out.put("CurrentVolume", "" + sound.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / loudest);
        } else if (action.equals("SetVolume")) {
            try {
                int wanted = Math.max(0, Math.min(100, Integer.parseInt(argument(body, "DesiredVolume").trim())));
                sound.setStreamVolume(AudioManager.STREAM_MUSIC, (wanted * loudest + 50) / 100,
                        AudioManager.FLAG_SHOW_UI);
            } catch (NumberFormatException e) {
                throw new Refused(402, "Bad volume");
            }
        } else if (action.equals("GetMute")) {
            out.put("CurrentMute", sound.isStreamMute(AudioManager.STREAM_MUSIC) ? "1" : "0");
        } else if (action.equals("SetMute")) {
            String wanted = argument(body, "DesiredMute").trim();
            boolean mute = wanted.equals("1") || wanted.equalsIgnoreCase("true");
            sound.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    mute ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI);
        } else if (action.equals("GetProtocolInfo")) {
            out.put("Source", "");
            out.put("Sink", SINK);
        } else if (action.equals("GetCurrentConnectionIDs")) {
            out.put("ConnectionIDs", "0");
        } else if (action.equals("GetCurrentConnectionInfo")) {
            out.put("RcsID", "0");
            out.put("AVTransportID", "0");
            out.put("ProtocolInfo", "");
            out.put("PeerConnectionManager", "");
            out.put("PeerConnectionID", "-1");
            out.put("Direction", "Input");
            out.put("Status", "OK");
        } else {
            throw new Refused(401, "Unknown action");
        }
        return out;
    }

    // Events

    private void subscribe(Socket socket, String path, Map<String, String> headers) throws IOException {
        String id = headers.get("sid");
        if (id == null) {
            Matcher m = Pattern.compile("<(http://[^>]+)>").matcher(String.valueOf(headers.get("callback")));
            URL callback = m.find() ? new URL(m.group(1)) : null;
            // Events only go back to whoever asked, never to a third machine.
            if (callback == null || subscribers.size() > 20
                    || !InetAddress.getByName(callback.getHost()).equals(socket.getInetAddress())) {
                reply(socket, "412 Precondition Failed", "", "");
                return;
            }
            Subscriber subscriber = new Subscriber();
            subscriber.callback = callback;
            subscriber.service = path.endsWith("avt") ? TRANSPORT : path.endsWith("rc") ? RENDERING : CONNECTION;
            id = "uuid:" + UUID.randomUUID();
            subscribers.put(id, subscriber);
            reply(socket, "200 OK", "SID: " + id + "\r\nTIMEOUT: Second-1800\r\n", "");
            if (subscriber.service.equals(TRANSPORT)) stateChanged(player.state());
        } else {
            reply(socket, "200 OK", "SID: " + id + "\r\nTIMEOUT: Second-1800\r\n", "");
        }
    }

    private void publish(final String service, final String metadata, final String change) {
        try {
            events.execute(new Runnable() {
                @Override
                public void run() {
                    for (Map.Entry<String, Subscriber> entry : subscribers.entrySet()) {
                        Subscriber subscriber = entry.getValue();
                        if (!subscriber.service.equals(service)) continue;
                        String event = "<Event xmlns=\"urn:schemas-upnp-org:metadata-1-0/" + metadata
                                + "/\"><InstanceID val=\"0\">" + change + "</InstanceID></Event>";
                        if (!deliver(entry.getKey(), subscriber, event)) subscribers.remove(entry.getKey());
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            // stopping
        }
    }

    // HttpURLConnection refuses the NOTIFY method, so this writes the request itself.
    private boolean deliver(String id, Subscriber subscriber, String event) {
        URL to = subscriber.callback;
        byte[] body = ("<?xml version=\"1.0\"?><e:propertyset xmlns:e=\"urn:schemas-upnp-org:event-1-0\">"
                + "<e:property><LastChange>" + escape(event) + "</LastChange></e:property></e:propertyset>")
                .getBytes(UTF8);
        int port = to.getPort() < 0 ? 80 : to.getPort();
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(to.getHost(), port), 2000);
            socket.setSoTimeout(2000);
            OutputStream out = socket.getOutputStream();
            out.write(("NOTIFY " + (to.getFile().length() > 0 ? to.getFile() : "/") + " HTTP/1.1\r\nHOST: "
                    + to.getHost() + ":" + port + "\r\nCONTENT-TYPE: text/xml; charset=\"utf-8\"\r\n"
                    + "NT: upnp:event\r\nNTS: upnp:propchange\r\nSID: " + id + "\r\nSEQ: " + subscriber.sequence++
                    + "\r\nCONTENT-LENGTH: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(UTF8));
            out.write(body);
            out.flush();
            socket.getInputStream().read();
            return true;
        } catch (IOException e) {
            return false;
        } finally {
            try {
                socket.close();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }
}
