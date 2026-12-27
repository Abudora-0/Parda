package app.parda.phone;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAKeyGenParameterSpec;
import java.util.Base64;

/** The RSA key that identifies this phone to a TV, in the forms adbd expects. */
final class AdbKey {
    private static final int BYTES = 256;
    private static final BigInteger EXPONENT = RSAKeyGenParameterSpec.F4;

    // Tells the signature that the 20 byte token is already a SHA-1 digest.
    private static final byte[] SHA1_PREFIX = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02,
            0x1a, 0x05, 0x00, 0x04, 0x14};

    // Only the plain interface: Android's own keys do not offer the CRT one.
    private final RSAPrivateKey key;

    private AdbKey(RSAPrivateKey key) {
        this.key = key;
    }

    /** Reads the key, making one the first time. */
    static AdbKey load(File file) throws GeneralSecurityException, IOException {
        if (!file.exists()) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(new RSAKeyGenParameterSpec(BYTES * 8, EXPONENT));
            try (OutputStream out = new FileOutputStream(file)) {
                out.write(generator.generateKeyPair().getPrivate().getEncoded());
            }
        }
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(Files.readAllBytes(file.toPath()));
        return new AdbKey((RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(spec));
    }

    byte[] sign(byte[] token) throws GeneralSecurityException {
        Signature signature = Signature.getInstance("NONEwithRSA");
        signature.initSign(key);
        signature.update(SHA1_PREFIX);
        signature.update(token);
        return signature.sign();
    }

    /** The mincrypt public key struct in base64, followed by a name and a null byte. */
    byte[] publicKey(String name) {
        BigInteger n = key.getModulus();
        BigInteger word = BigInteger.ONE.shiftLeft(32);
        BigInteger inverse = word.subtract(n.mod(word).modInverse(word));
        BigInteger rr = BigInteger.ONE.shiftLeft(BYTES * 16).mod(n);

        ByteBuffer struct = ByteBuffer.allocate(12 + 2 * BYTES).order(ByteOrder.LITTLE_ENDIAN);
        struct.putInt(BYTES / 4);
        struct.putInt(inverse.intValue());
        struct.put(littleEndian(n));
        struct.put(littleEndian(rr));
        struct.putInt(EXPONENT.intValue());
        return (Base64.getEncoder().encodeToString(struct.array()) + " " + name + "\0").getBytes(Protocol.UTF8);
    }

    private static byte[] littleEndian(BigInteger value) {
        byte[] big = value.toByteArray();
        byte[] little = new byte[BYTES];
        for (int i = 0; i < big.length && i < BYTES; i++) little[i] = big[big.length - 1 - i];
        return little;
    }
}
