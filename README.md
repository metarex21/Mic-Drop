# Mic Drop

Android app that controls a DJI Osmo Action 4 over Bluetooth, as the first step toward synced two-mic recording with DJI Mic Minis.

## Status (0.2)
- Connects and pairs with the camera
- Starts and stops recording, and follows the camera's own record button
- Saves a log to Downloads
- Not yet: phone audio from the Mic Mini receiver

## Layout
- `src/app/micdrop/Main.java`: screen and Bluetooth connection
- `src/app/micdrop/Frame.java`: DJI R SDK frame format and checksums
- `src/app/micdrop/AppLog.java`: log file and export

## Build
See the top of `build.sh`. Keep your signing key out of the repo.

## Protocol
Based on DJI's [Osmo-GPS-Controller-Demo](https://github.com/dji-sdk/Osmo-GPS-Controller-Demo).
