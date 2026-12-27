#pragma once

#include "common.h"

// Parda.exe is its own installer: it carries the TV files and adb as resources.

// The path of a bundled file, unpacking it first if needed.
std::wstring assetPath(const wchar_t* name);

// Handles --install, --update, --uninstall and running as PardaSetup.exe. Returns true if the
// program should exit afterwards.
bool runSetup(const std::wstring& commandLine);

// Sent to a running Parda to make it quit, tray and all.
constexpr UINT QuitRequest = WM_APP + 6;
constexpr wchar_t AppName[] = L"Parda";
constexpr wchar_t AppVersion[] = L"1.1.1";
