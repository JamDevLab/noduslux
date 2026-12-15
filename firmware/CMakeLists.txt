# NodusLux module firmware for a classic ESP32 (ESP-IDF 5.4 or newer, built with 5.5).
cmake_minimum_required(VERSION 3.16)
# The app compares this version with the firmware it ships (protocol/README.md, "hello").
set(PROJECT_VER "0.3.0")
include($ENV{IDF_PATH}/tools/cmake/project.cmake)
project(noduslux)
