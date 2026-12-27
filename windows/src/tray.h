#pragma once

#include "app.h"

// The notification area icon and its right-click menu (drawn to match the window).
void addTrayIcon(App& app);
void removeTrayIcon(App& app);
void updateTrayTip(App& app);
void showTrayHint(App& app);
void showTrayMenu(App& app, std::function<void()> open, std::function<void()> quit);
