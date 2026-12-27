# Mic Drop

Android app that controls a DJI Osmo Action 4 over Bluetooth, as the first step toward synced two-mic recording with DJI Mic Minis.

## Status (0.7)
- VBO and FIT export, g-force calibration, audio with the screen locked
- Background GPS and motion logging with GPX export
- Gain, low cut and clipping warning
- Connects and pairs with the camera
- Starts and stops recording, and follows the camera's own record button
- Saves a log to Downloads
- Records phone audio from a USB receiver or Bluetooth mic to Music/Mic Drop
- Not yet: background recording, automatic sync

## Layout
- `src/app/micdrop/Main.java`: screen and Bluetooth connection
- `src/app/micdrop/Frame.java`: DJI R SDK frame format and checksums
- `src/app/micdrop/AppLog.java`: log file and export

## Build
See the top of `build.sh`. Keep your signing key out of the repo.

## Protocol
Based on DJI's [Osmo-GPS-Controller-Demo](https://github.com/dji-sdk/Osmo-GPS-Controller-Demo).

## Privacy
No internet permission and no analytics. The microphone is used while the app is on screen; takes stay on the phone. Location is used to find the camera and, during a session, to record your route. Sessions stay on the phone until you export them. Pairing data is left out of logs.

## Credits
Protocol based on DJI's demo, MIT License, Copyright (c) 2025 SZ DJI Technology Co., Ltd.
