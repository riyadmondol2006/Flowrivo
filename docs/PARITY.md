# How Flowrivo compares with Tasker 6.8.2 beta

This file is made from the code by `tools/parity.sh`, and a test fails when it's out of date. Don't edit it by hand.

| | In the original | In Flowrivo | Same | Better | Limited | Left out | Missing | Obsolete, not counted |
|---|---|---|---|---|---|---|---|---|
| Actions | 388 | 386 | 352 | 9 | 25 | 2 | 0 | 38 |
| Events | 82 | 82 | 74 | 1 | 7 | 0 | 0 | 11 |
| States | 53 | 52 | 46 | 1 | 5 | 1 | 0 | 0 |

Flowrivo has 418 actions and 152 triggers in all. 74 actions and 18 triggers have no counterpart in the original.

"Limited" means Android, or a deliberate choice, makes it work differently. "Same" means the same job is covered, not that every option was tried on a phone. "Not carried over" lists the original's options that an import can't use. 222 of 1442 options are on that list. Obsolete items are deprecated actions, Zoom, and plugins for apps that are gone.

## Actions

### Alert

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Beep | 171 | Beep | Same | Do At Time |
| Flash | 548 | Flash | Same | Tasker Layout, Icon Size, Continue Task Immediately, Show Over Everything, ID |
| HTML Popup | 941 | Web pop-up | Same | Layout, Show Over Keyguard |
| Menu | 551 | Choose from a list | Same | Background Image, Layout, Show Over Keyguard |
| Morse | 172 | Morse code | Same |  |
| Notify | 523 | Notification | Better. Buttons, reply box, picture and progress in one step | Intensity Pattern |
| Notify Cancel | 779 | Remove notification | Same |  |
| Notify LED | 525 | Notification with light | Same |  |
| Notify Sound | 538 | Notification with sound | Same |  |
| Notify Vibrate | 536 | Notification with vibration | Same |  |
| Popup | 550 | Message box | Same | Layout, Show Over Keyguard |
| Popup Task Buttons | 552 | Pop-up with tasks | Same | Mode, Background Image, Layout, Show Over Keyguard |
| Say | 559 | Say | Same | Network |
| Say To File | 699 | Say to file | Same | Network |
| Say WaveNet | 334 | Say with Google voice | Limited. Your own Google Cloud key | Respect Audio Focus |
| Set Light | 999 | LED and backlight | Same |  |
| Shut Up | 697 | Stop speaking | Same |  |
| Torch | 511 | Torch | Same |  |
| Vibrate | 61 | Vibrate | Same |  |
| Vibrate Pattern | 62 | Vibrate pattern | Same |  |

### App

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| App Info | 335 | App info | Same | Ignore Packages, Ignore Unlaunchable Apps |
| Go Home | 25 | Go home | Same | Page, Package |
| Kill App | 18 | Close app | Same |  |
| Launch App | 20 | Open app | Same |  |
| List Apps | 815 | List apps | Same |  |
| Load Last App | 22 | Previous app | Same |  |
| Shortcut | 370 | Run app shortcut | Same |  |
| Show Recents | 247 | Recent apps | Same |  |
| Test App | 344 | App info | Same |  |
| Toggle Split Screen | 244 | Split screen | Same |  |

### App itself

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Change Icon Set | 140 | Status icon | Limited. There are no icon sets. Changes the status icon only |  |
| Clear Quick Setting Tile | 487 | Clear tile | Same |  |
| Command | 385 | Send command | Same |  |
| Data Backup | 322 | Back up Flowrivo | Same | Google Drive Account |
| Disable | 139 | Stop or restart Flowrivo | Same |  |
| Edit Scene | 143 | Edit screen | Same | Element |
| Edit Task | 142 | Edit task | Same | Action |
| Import Data | 153 | Import | Same |  |
| Profile Status | 159 | Turn flow on or off | Same |  |
| Query Action | 134 | Pick and run any action | Same |  |
| Remote Action Execution | 462 | Remote control address | Same |  |
| Restart Tasker | 430 | Stop or restart Flowrivo | Same | Only Monitor |
| Set Tasker Icon | 138 | Status icon | Same |  |
| Set Tasker Pref | 133 | Change Flowrivo setting | Same | Value |
| Set Widget Icon | 152 | Update widget | Same |  |
| Set Widget Label | 155 | Update widget | Same |  |
| Set up Quick Setting Tile | 162 | Quick settings tile | Same |  |
| Setup App Shortcuts | 161 | App icon shortcuts | Same |  |
| Show Active Profiles | 454 | Open Flowrivo | Same |  |
| Show Prefs | 147 | Open Flowrivo | Same |  |
| Show Runlog | 148 | Open Flowrivo | Same |  |
| Show Running Tasks | 452 | Open Flowrivo | Same |  |
| Tasker Function | 365 | Section | Limited. Notification throttling and a few others. The rest have their own actions |  |
| Test Tasker | 347 | Flowrivo info | Same |  |
| Timer Widget Control | 544 | Set timer | Same |  |
| Timer Widget Set | 546 | Set timer | Same |  |
| Wait For Command | 478 | Wait for command | Same |  |
| Widget v2 | 461 | Update widget | Limited. Widgets are drawn in the designer instead of picked from fixed layouts | Background Colour, Text Styles, Image Tints, Image Sizes, Tasks, Commands, Command Prefix, Custom Layout, Material You Colors, Number of Columns, Continue Task Immediately |

### Audio

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Accessibility Volume | 387 | Accessibility volume | Same |  |
| Alarm Volume | 303 | Alarm volume | Better. Also takes 50%, +1 and -1, and checks the result |  |
| Assistant Volume | 477 | Assistant volume | Same |  |
| BT Voice Volume | 311 | Bluetooth call volume | Same |  |
| DTMF Volume | 309 | Dial tone volume | Same |  |
| Default Ringtone | 457 | Default ringtone | Same |  |
| Haptic Feedback | 177 | Touch vibration | Same |  |
| In-Call Volume | 306 | Call volume | Same |  |
| Interrupt Mode | 312 | Do Not Disturb | Same | Suppressed Effects |
| Media Volume | 307 | Media volume | Better. Also takes 50%, +1 and -1, and checks the result |  |
| Mic Mute | 301 | Mute microphone | Same |  |
| Notification Pulse | 259 | Notification light | Same |  |
| Notification Volume | 305 | Notification volume | Same |  |
| Ringer Volume | 304 | Ring volume | Better. Also takes 50%, +1 and -1, and checks the result |  |
| Silent Mode | 310 | Sound mode | Same |  |
| Sound Effects | 136 | Touch sounds | Same |  |
| Sound Mode | 313 | Sound mode | Same | Ignore DND |
| Speakerphone | 254 | Speakerphone | Same |  |
| System Volume | 308 | System volume | Same |  |
| Vibrate On Notify | 258 | Vibrate for notifications | Same |  |
| Vibrate On Ringer | 256 | Vibrate when ringing | Same |  |

### Calendar

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Calendar Insert | 567 | Add or change event | Same |  |
| Edit Calendar Attendee | 467 | Change guest | Same | Relationship, Type |
| Edit Calendar Event | 464 | Add or change event | Same | Organizer |
| Edit Calendar Reminder | 465 | Change reminder | Same |  |
| Edit Calendar Via App | 463 | Edit event in calendar app | Same | Continue Task Immediately |
| Get Calendar Attendees | 468 | Get guests | Same | Attendee ID, Calendar |
| Get Calendar Events | 418 | Get events | Same |  |
| Get Calendar Reminders | 466 | Get reminders | Same | Reminder ID, Calendar |

### Code

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| ADB Wifi | 375 | ADB over Wi-Fi | Same | Enable Debugging (Check Help), Result Encoding |
| Java Code | 474 | Java code | Same |  |
| Java Function | 664 | Java code | Limited. Becomes a line of Java code to check |  |
| Java Object | 665 | Java code | Limited. Objects aren't kept between steps |  |
| JavaScript | 131 | JavaScript file | Same |  |
| JavaScriptlet | 129 | JavaScript | Better. Can run any Flowrivo action |  |
| Run SL4A Script | 112 | Termux script | Limited. SL4A is gone. Runs scripts in Termux |  |
| Run Shell | 123 | Shell command | Same | Use Global Namespace, Use Tasker Settings |

### Display

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Auto Brightness | 808 | Adaptive brightness | Same |  |
| Car Mode | 988 | Car mode | Same |  |
| Display AutoRotate | 822 | Auto-rotate | Same |  |
| Display Brightness | 810 | Brightness | Better. Also takes 50%, +10 and -10 | Disable Safeguard, Ignore Current Level, Immediate Effect |
| Display Size | 316 | Display size | Same |  |
| Display Timeout | 812 | Screen timeout | Same |  |
| Force Rotation | 318 | Force rotation | Same | Alternative Method (Check Help) |
| Get Screen Info (Assistant) | 421 | Read screen | Same |  |
| Immersive Mode | 906 | Hide system bars | Limited. Newer Android versions may ignore it |  |
| Keyguard | 150 | Lock screen | Same |  |
| Lock | 15 | Lock with a code | Same | Full Screen, Background Image, Layout |
| Night Mode | 989 | Dark theme | Same |  |
| Screen Capture | 374 | Record screen | Better. No screen capture prompt once a shell is connected | Sound, Video Encoder, Resolution, Video Bitrate, Video Framerate |
| Set Wallpaper | 109 | Wallpaper | Same | Scale, Crop, Center |
| Status Bar | 512 | Notification shade | Same |  |
| Status Bar Icons | 907 | Status bar icons | Same |  |
| Stay On | 820 | Stay awake while charging | Same |  |
| System Lock | 16 | Turn screen off | Same |  |
| Take Screenshot | 176 | Screenshot | Same |  |
| Test Display | 348 | Display details | Same | Data |
| Turn Off | 248 | Turn screen off | Same | Dim, Lock |
| Turn On | 806 | Turn screen on | Same | Block Time (Check Help) |

### File

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Browse Files | 900 | Browse files | Same | Directory, Match, Include Hidden Files |
| Copy Dir | 405 | Copy | Same | Use Global Namespace |
| Copy File | 404 | Copy | Same | Use Global Namespace |
| Create Directory | 409 | Create folder | Same | Use Global Namespace |
| Delete Directory | 408 | Delete folder | Same | Use Global Namespace |
| Delete File | 406 | Delete file | Same | Use Global Namespace |
| GUnzip | 476 | Un-GZip | Same |  |
| GZip | 475 | GZip | Same |  |
| Get Files/Folders Properties | 446 | File details | Same | Type, Other Filters, Recurse, Sort |
| List Files | 412 | List files | Same | Use Global Namespace |
| Move | 400 | Move or rename | Same | Use Global Namespace |
| Open File | 102 | Open file | Same |  |
| Read Binary | 776 | Read as Base64 | Same |  |
| Read File | 417 | Read file | Same |  |
| Read Line | 415 | Read line | Same |  |
| Read Paragraph | 416 | Read paragraph | Same |  |
| Remount | 124 | Make system writable | Limited. Android 10 and later can't remount system partitions |  |
| SQL Query | 667 | Query database | Same | Mode, Use Global Namespace |
| Share File | 376 | Share | Same | Show Chooser Dialog |
| Test File | 342 | File details | Same | Use Root, Use Global Namespace |
| UnZip | 422 | Unzip | Same |  |
| Write Binary | 775 | Write from Base64 | Same |  |
| Write File | 410 | Write file | Same |  |
| Zip | 420 | Zip | Same |  |

### Google Drive

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| GD Download | 326 | Download from Google Drive | Limited. Your own Google client id | Google Drive Account |
| GD List | 324 | List Google Drive files | Limited. Your own Google client id | Google Drive Account |
| GD Sign In | 327 | Google Drive sign in | Limited. Your own Google client id |  |
| GD Trash | 325 | Google Drive bin | Limited. Your own Google client id | Google Drive Account, Remote Name |
| GD Upload | 321 | Upload to Google Drive | Limited. Your own Google client id | Google Drive Account |

### Image

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Crop Image | 189 | Crop image | Same |  |
| Filter Image | 185 | Image filter | Same |  |
| Flip Image | 190 | Flip image | Same |  |
| Get Pixel Colors | 414 | Read colours | Same |  |
| Load Image | 188 | Load image | Same | Respect EXIF Orientation |
| Resize Image | 193 | Resize image | Same |  |
| Rotate Image | 191 | Rotate image | Same |  |
| Save Image | 187 | Save image | Same |  |

### Input

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Authentication Dialog | 314 | Fingerprint or PIN check | Same | Number Of Attempts, Confirmation Required |
| Back Button | 245 | Press system button | Same |  |
| Button | 703 | Send key | Same |  |
| Close System Dialogs | 513 | Close system pop-ups | Same |  |
| Device Control (Power Menu Action) | 384 | Device control | Same | Range Format |
| Dpad | 701 | Send key | Same |  |
| Get Voice | 903 | Listen | Same | Hide Dialog |
| Input Dialog | 360 | Ask for text | Same |  |
| Input Method Select | 804 | Choose keyboard | Same |  |
| Keyboard | 328 | Send key presses | Same | "Don't Restore Keyboard" |
| List Dialog | 378 | Choose from a list | Better. Search box and JSON lists | Use HTML, First Visible Index |
| Long Power Button | 246 | Press system button | Same |  |
| Navigation Bar | 329 | Navigation bar buttons | Limited. Stock-like phones with button navigation |  |
| Pick Input Dialog | 390 | Pick a value | Same |  |
| Pick Photos | 407 | Pick photos | Same |  |
| Progress Dialog | 391 | Progress box | Same | Animation Images, Animation Tint, Frame Duration, Use HTML |
| Request Add Tile | 413 | Offer to add tile | Same |  |
| Soft Keyboard | 987 | Show or hide keyboard | Same |  |
| System Screenshot | 249 | Press system button | Same |  |
| Text/Image Dialog | 377 | Message box | Same | Max Width Or Height |
| Type | 702 | Type text | Same |  |
| Voice Command | 904 | Open assistant | Same |  |

### Location

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| GPS | 332 | Location switch | Same |  |
| Get Location | 902 | Get location | Same | Keep Tracking |
| Get Location v2 | 366 | Get location | Same | Min Speed Accuracy (m/s), Force High Accuracy |
| Get Sunrise/Sunset Times | 473 | Sunrise and sunset | Same |  |
| Location Mode | 905 | Location switch | Same |  |
| Open Map | 119 | Open map | Same |  |
| Pick Location | 368 | Pick a place | Same | Select Radius, Type |
| Stop Location | 901 | Stop location | Same | Source |

### Matter

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Matter Light (Experimental) | 438 |  | Left out. Matter needs Google's home service and a commissioned fabric. Use Home Assistant service or Publish MQTT message |  |

### Media

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| MIDI Play | 156 | Play notes | Same | Locality |
| Media Button Events | 490 | Use headset buttons | Same | Use New API |
| Media Control | 443 | Control playback | Same | Simulate Media Button, Use Notification If Available |
| Music Back | 453 | Skip back | Same |  |
| Music Play | 445 | Play sound file | Same |  |
| Music Play Dir | 447 | Play folder | Same | Audio Only, Flash |
| Music Skip | 451 | Skip forward | Same |  |
| Music Stop | 449 | Stop Flowrivo's music | Same |  |
| Play Ringtone | 192 | Play ringtone | Same |  |
| Record Audio | 455 | Record audio | Same | Format |
| Record Audio Stop | 657 | Stop recording | Same |  |
| Scan Media | 459 | Refresh gallery | Same |  |
| Stop Ringtone | 489 | Stop ringtone | Same |  |
| Take Photo | 101 | Take photo | Same | Discreet, Resolution, Scene Mode, White Balance, Flash Mode, Focus Mode |
| Test Media | 343 | What's playing | Same | Data |

### Net

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Airplane Radios | 323 | Airplane mode radios | Same |  |
| Auto-Sync | 331 | Auto-sync | Same |  |
| Bluetooth | 294 | Bluetooth | Same |  |
| Bluetooth Connection | 340 | Connect Bluetooth device | Same |  |
| Bluetooth ID | 295 | Bluetooth name | Same |  |
| Bluetooth Info | 358 | Bluetooth info | Same |  |
| Browse URL | 104 | Open web page | Same |  |
| Compose Email | 125 | Write email | Same |  |
| Connect To WiFi | 398 | Connect to Wi-Fi | Limited. Android asks for the network's password |  |
| Get Network Data Usage | 352 | Data usage | Same | SIM Card |
| Get Network Info | 432 | Network info | Same | Get Cell Info |
| HTTP Auth | 351 | Sign in to an API | Same | Timeout (Seconds) |
| HTTP Get | 118 | HTTP GET | Same |  |
| HTTP Head | 117 | HTTP HEAD | Same |  |
| HTTP Post | 116 | HTTP POST | Same |  |
| HTTP Request | 339 | HTTP request | Same |  |
| HTTP Response | 380 | HTTP response | Same | File Inline |
| Mobile Data 2G/3G | 735 | Mobile network type | Same |  |
| Mobile Network Type | 363 | Mobile network type | Same |  |
| NFC Tag | 330 | Write NFC tag | Same |  |
| Network Access | 173 | Block app's internet | Same |  |
| Ping | 320 | Ping | Same |  |
| Test Net | 341 | Network info | Same | Data |
| USB Tether | 114 | USB tethering | Same |  |
| WiFi | 425 | Wi-Fi | Same |  |
| WiFi Net | 426 | Wi-Fi reconnect | Same | Force, Report Failure |
| WiFi Sleep | 427 | Wi-Fi sleep policy | Limited. Android 11 and later ignore the setting |  |
| WiFi Tether (Hotspot) | 113 | Wi-Fi hotspot | Same | Keep Wi-Fi when turning on |
| WiMax | 439 |  | Left out. WiMAX networks no longer exist |  |

### Phone

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Bluetooth Voice | 296 | Bluetooth voice | Same |  |
| Call | 90 | Call | Same |  |
| Call Block | 95 | Call screening | Limited. Android no longer lets apps block calls you make. Blocks incoming calls instead | Info |
| Call Divert | 97 | Call screening | Limited. Android no longer lets apps divert calls | Info |
| Call Log | 910 | Show call history | Same | Action |
| Call Revert | 99 | Clear call rules | Same | Info |
| Call Screening | 386 | Call screening | Limited. Rules start with the caller's next call |  |
| Compose MMS | 111 | Write picture message | Same |  |
| Compose SMS | 250 | Write text | Same |  |
| Contact Via App | 381 | Message through app | Same | Back Out |
| Contacts | 909 | Show contacts | Same | Type |
| End Call | 733 | End call | Same |  |
| Radio | 732 | Mobile radio | Same |  |
| Send Data SMS | 42 | Send data SMS | Same |  |
| Send SMS | 41 | Send text | Same | Store In Messaging App |
| Set SMS App | 252 | Set default app | Same |  |
| Silence Ringer | 734 | Silence ringer | Same |  |
| Take Call | 731 | Answer call | Same |  |
| Test Phone | 346 | Find contact | Same |  |

### Plugin

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Plugin | 1000 | Plugin | Same |  |

### Scene

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Create Scene | 46 | Section | Same |  |
| Destroy Scene | 49 | Close screen | Same |  |
| Element Add GeoMarker | 60 | Control map element | Same | Text Colour, Text Size, Spot Radius (Metres), Spot Colour, Icon |
| Element Back Colour | 55 | Element background | Same |  |
| Element Border | 56 | Element border | Same |  |
| Element Create | 69 | Add element | Same | Visible |
| Element Delete GeoMarker | 63 | Control map element | Same |  |
| Element Depth | 67 | Element layer | Same |  |
| Element Destroy | 73 | Remove element | Same |  |
| Element Focus | 68 | Element focus | Same |  |
| Element Image | 66 | Element image | Same |  |
| Element Map Control | 64 | Control map element | Same |  |
| Element Position | 57 | Move or resize element | Same | Orientation |
| Element Size | 58 | Move or resize element | Same | Orientation |
| Element Text | 51 | Element text | Same | Selection |
| Element Text Colour | 54 | Element text colour | Same |  |
| Element Text Size | 71 | Element text size | Same |  |
| Element Value | 50 | Change element | Same |  |
| Element Video Control | 612 | Control video element | Same |  |
| Element Visibility | 65 | Element visibility | Same | Animation Time (MS), Continue Task Immediately |
| Element Web Control | 53 | Control web element | Same |  |
| Hide Scene | 48 | Close screen | Same | Animation |
| Show Scene | 47 | Show screen | Same | Animation, Show Exit Button, Show Over Keyguard, Allow Outside Boundaries, Blocking Overlay +, Overlay + |
| Test Element | 195 | Read element | Same |  |
| Test Scene | 194 | Check screen | Same |  |

### Scene v2

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Dismiss Scene v2 | 480 | Close screen | Same |  |
| Get Scene v2 Values | 483 | Read element | Same |  |
| Run Scene v2 Action | 485 | Fire screen event | Limited. Common element actions. Others arrive as screen events | Property Type |
| Show Scene v2 | 479 | Show screen | Same | Show Animation, Dismiss Animation, Show Over Everything, Long-Click Root To Dismiss, Physical Display |
| Trigger Scene v2 Event | 991 | Fire screen event | Same | Event Param Names, Event Output Names, Event Output Values |
| Update Scene v2 | 481 | Change element | Same | Local Variable Passthrough, Limit Passthrough To |
| Update Scene v2 Overlay | 482 | Move floating screen | Same | Blocking Overlay, Transition Duration (ms), Transition Easing |
| Wait For Scene v2 Result | 484 | Wait for screen | Same |  |

### Settings

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| APN Settings | 202 | Access points | Same |  |
| Accessibility Settings | 236 | Accessibility | Same |  |
| Add Account Settings | 199 | Add account | Same |  |
| Airplane Mode Settings | 201 | Airplane mode | Same |  |
| All Settings | 200 | All settings | Same |  |
| Android Beam Settings | 957 | NFC | Same |  |
| App Manage Settings | 226 | Manage apps | Same |  |
| App Settings | 216 | App details | Same |  |
| Battery Settings | 251 | Battery | Same |  |
| Bluetooth Settings | 218 | Bluetooth | Same |  |
| Custom Setting | 235 | Change any setting | Same | Use Root |
| Date Settings | 203 | Date and time | Same |  |
| Developer Settings | 197 | Developer options | Same |  |
| Device Info Settings | 198 | About phone | Same |  |
| Dictionary Settings | 234 | Personal dictionary | Same |  |
| Display Settings | 222 | Display | Same |  |
| Dream Settings | 959 | Screen saver | Same |  |
| InputMethod Settings | 210 | Keyboards | Same |  |
| Internal Storage Settings | 204 | Storage | Same |  |
| Locale Settings | 224 | Languages | Same |  |
| Location Settings | 208 | Location | Same |  |
| Memory Card Settings | 227 | Memory card | Same |  |
| Mobile Data Settings | 220 | Mobile data | Same |  |
| NFC Payment Settings | 958 | Contactless payments | Same |  |
| NFC Settings | 956 | NFC | Same |  |
| Network Operator Settings | 228 | Mobile operators | Same |  |
| Notification Category Info | 338 | Notification category info | Limited. Flowrivo's own categories, as in the original |  |
| Notification Listener Settings | 237 | Notification access | Same |  |
| Notification Settings | 337 | App notifications | Same |  |
| Power Usage Settings | 257 | Battery Saver | Same |  |
| Print Settings | 239 | Printing | Same |  |
| Privacy Settings | 238 | Privacy | Same |  |
| Quick Launch Settings | 229 | Keyboard shortcuts | Same |  |
| Quick Settings | 219 | Notification shade | Same |  |
| Search Settings | 231 | Search | Same |  |
| Security Settings | 230 | Security | Same |  |
| Settings Panel | 383 | Quick panel | Same | Continue Task Immediately |
| Sound Settings | 232 | Sound | Same |  |
| Sync Settings | 211 | Sync | Same |  |
| WIFI IP Settings | 212 | Wi-Fi details | Same |  |
| WIFI Settings | 206 | Wi-Fi | Same |  |
| Wireless Settings | 214 | Network | Same |  |

### System

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Accessibility Services | 431 | Accessibility services | Same |  |
| Ask Permissions | 319 | Ask for permissions | Same | Prompt If Not Granted |
| CPU | 915 | Shell command | Same |  |
| Cancel Alarm | 165 | Dismiss alarm | Same |  |
| Device Admin/Owner | 379 | Device owner tools | Same |  |
| Get Battery Info | 424 | Battery info | Same |  |
| Get Clipboard | 402 | Read clipboard | Limited. Android 10 and later need Flowrivo in front for a moment |  |
| Get Keyboard Info | 470 | Keyboard info | Same |  |
| Get Material You Colors | 397 | Material You colours | Same |  |
| Power Mode | 175 | Battery Saver | Same |  |
| Quick Setting Add | 157 | Quick settings tile | Limited. Uses Flowrivo's own numbered tiles |  |
| Quick Setting Remove | 158 | Clear tile | Limited. Uses Flowrivo's own numbered tiles |  |
| Reboot | 59 | Restart or shut down | Same |  |
| Search | 100 | Web search | Same | Web Search |
| Send Intent | 877 | Send intent | Same |  |
| Sensor Info | 372 | Sensor info | Same |  |
| Set Alarm | 566 | Set alarm | Same | Vibrate |
| Set Assistant | 362 | Set assistant | Same |  |
| Set Clipboard | 105 | Copy to clipboard | Same |  |
| Set Device Effects | 460 | Do Not Disturb display effects | Same |  |
| Set Keyboard | 469 | Set keyboard | Same |  |
| Set Timezone | 440 | Set time zone | Same |  |
| Show Alarms | 166 | Show alarms | Same |  |
| Start System Timer | 543 | Start clock timer | Same |  |
| Test Next Alarm | 364 | Next alarm | Same |  |
| Test Sensor | 373 | Read sensor | Same | Convert Orientation |
| Test System | 349 | Phone details | Same | Data |

### Task

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Anchor | 300 | Section | Same |  |
| Else | 43 | Otherwise | Same |  |
| End For | 40 | End for | Same |  |
| End If | 38 | End if | Same |  |
| For | 39 | For each | Same |  |
| Goto | 135 | Go to | Same |  |
| If | 37 | If | Same |  |
| Perform Task | 130 | Run task | Same | Priority |
| Return | 126 | Return | Same | Replace On Passthrough, Limit Passthrough To |
| Stop | 137 | Stop | Same |  |
| Wait | 30 | Wait | Same |  |
| Wait Until | 35 | Wait until | Same |  |

### Variables

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Array Clear | 357 | Clear list | Same |  |
| Array Compare | 448 | Compare lists | Same |  |
| Array Pop | 356 | Take from list | Same |  |
| Array Process | 369 | Sort or tidy list | Same |  |
| Array Push | 355 | Add to list | Same |  |
| Array Set | 354 | Set list | Same |  |
| Arrays Merge | 393 | Combine lists | Same | Replace Variables In Arrays |
| Format JSON | 488 | Format JSON | Same |  |
| Multiple Variables Set | 389 | Set several variables | Same |  |
| Parse/Format DateTime | 394 | Date and time | Better. Weeks, months and years too | Get All Details, Do Maths |
| Set Variable Structure Type | 392 | Set structure type | Same | Prevent JSON Smart Search |
| Simple Match/Regex | 396 | Match pattern | Same |  |
| Test Variable | 345 | Inspect text | Same |  |
| Variable Add | 888 | Add to variable | Same |  |
| Variable Clear | 549 | Clear variable | Same |  |
| Variable Convert | 596 | Convert | Same |  |
| Variable Join | 592 | Join list | Same |  |
| Variable Map | 399 | Scale number | Same |  |
| Variable Query | 595 | Ask for text | Same | Background Image, Layout, Show Over Keyguard |
| Variable Randomize | 545 | Random number | Same |  |
| Variable Search Replace | 598 | Find and replace | Same |  |
| Variable Section | 597 | Part of text | Same |  |
| Variable Set | 547 | Set variable | Same |  |
| Variable Split | 590 | Split text | Same |  |
| Variable Subtract | 890 | Subtract from variable | Same |  |

## Events

### Event

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Accessibility Services Changed | 2098 | Accessibility services changed | Same |  |
| Alarm Changed | 2084 | Next alarm changed | Same |  |
| Alarm Clock | 305 | Alarm rings | Same |  |
| Alarm Done | 306 | Alarm stopped | Same |  |
| Any Sensor | 2088 | Any sensor | Same | Convert Orientation |
| App Changed | 2078 | App changed | Same |  |
| Assistance Request | 201 | Assistant gesture | Same | Extras |
| Assistant Action | 2093 | Assistant shortcut | Same |  |
| BT Connection | 2080 | Bluetooth device comes or goes | Same |  |
| Battery Changed | 203 | Battery changed | Same |  |
| Battery Full | 205 | Battery full | Same |  |
| Battery Overheating | 206 | Battery overheating | Same |  |
| Button Widget Clicked | 462 | Button tapped | Same | New Button State |
| Button: Camera | 215 | Key pressed | Same |  |
| Button: Long Search | 216 | Assistant gesture | Same |  |
| Calendar Changed | 2102 | Calendar changed | Limited. Android doesn't say what changed | Added, Updated, Deleted, Other |
| Call Screened | 2094 | Call screened | Same |  |
| Card Mounted | 134 | Storage added | Same | Card Title |
| Card Removed | 136 | Storage pulled out | Same |  |
| Card Unmounted | 135 | Storage ejected | Same |  |
| Clipboard Changed | 2097 | Clipboard changed | Limited. Android 10 and later allow it only for the active keyboard |  |
| Command | 2091 | Command | Same |  |
| Custom Setting | 2075 | System setting changed | Same |  |
| Date Set | 300 | New day | Same |  |
| Device Boot | 411 | Phone starts | Same |  |
| Device Control Shown | 2092 | Device controls used | Same |  |
| Device Shutdown | 413 | Phone shuts down | Same |  |
| Device Storage Low | 422 | Storage nearly full | Same |  |
| Device Unlock Failed | 2099 | Wrong unlock | Same |  |
| Display Off | 210 | Screen turns off | Same |  |
| Display On | 208 | Screen turns on | Same |  |
| Display Unlocked | 1000 | Phone unlocked | Same |  |
| Extra Trigger | 2103 | Extra trigger | Same |  |
| File Attribute Change | 230 | File details changed | Same |  |
| File Closed | 224 | File closed | Same |  |
| File Deleted | 228 | File deleted | Same |  |
| File Modified | 222 | File changed | Same |  |
| File Moved | 220 | File moved | Same |  |
| File Opened | 226 | File opened | Same |  |
| Fingerprint Gesture | 2087 | Fingerprint swipe | Limited. Only phones with a rear fingerprint reader |  |
| Gesture | 3000 | Drawn gesture | Limited. Typed movements. Recorded gestures can't be imported |  |
| HTTP Request | 2089 | HTTP request | Better. Token and local-network checks |  |
| Intent Received | 599 | Broadcast received | Same |  |
| Locale Changed | 429 | Language changed | Same |  |
| Logcat Entry | 2085 | System log entry | Same |  |
| Missed Call | 2003 | Missed call | Same |  |
| Monitor Start | 307 | Flowrivo starts watching | Same |  |
| Music Track Changed | 2081 | Track changed | Same |  |
| NFC Tag | 2076 | NFC tag | Same |  |
| New Package | 450 | App installed | Same |  |
| New Window | 463 | Window opened | Same |  |
| Notification | 461 | Notification | Same |  |
| Notification Click | 2000 | Notification tapped | Same |  |
| Notification Removed | 464 | Notification removed | Same |  |
| Package Removed | 451 | App removed | Same |  |
| Package Updated | 453 | App updated | Same |  |
| Phone Idle | 4 | Call ends | Same |  |
| Phone Offhook | 2 | Call answered or dialled | Same |  |
| Phone Ringing | 6 | Phone rings | Same |  |
| Plugin | 10000 | Plugin event | Same |  |
| Quick Setting Clicked | 2050 | Tile tapped | Same |  |
| Received Data SMS | 8 | Data SMS received | Same |  |
| Received Share | 2101 | Shared to Flowrivo | Same | Share Trigger, Files, Action, Categories |
| Received Text | 7 | Text received | Limited. MMS arrives without its text | SIM Card, MMS Body |
| Remote Action Token Changed | 2100 | Remote token changed | Same |  |
| SMS Failure | 2010 | Text failed | Same |  |
| SMS Success | 2005 | Text sent | Same |  |
| Scene V2 | 2104 | Screen event | Same |  |
| Secondary App Opened | 2077 | Second launcher icon | Same |  |
| Shake | 3001 | Shake | Same |  |
| Significant Motion | 2083 | Significant motion | Same |  |
| Sleeping | 2096 | Fell asleep or woke | Limited. Flowrivo's own estimate, not Google's |  |
| Steps Taken | 309 | Steps taken | Same |  |
| Tick | 2095 | Tick | Same |  |
| Time/Date Set | 302 | Clock changed | Same |  |
| Timer Change | 303 | Timer finished | Same |  |
| Timezone Set | 304 | Time zone changed | Same |  |
| Variable Cleared | 3060 | Variable cleared | Same |  |
| Variable Set | 3050 | Variable set | Same |  |
| Volume Long Press | 2079 | Volume held, screen off | Same |  |
| Wallpaper Changed | 460 | Wallpaper changed | Same |  |
| Wifi Changed | 2105 | Wi-Fi changed | Limited. Network names need the location permission | Get SSID |

## States

### State

| Original | Code | Flowrivo | Status | Not carried over |
|---|---|---|---|---|
| Active User | 154 | User | Same |  |
| Airplane Mode | 100 | Airplane mode | Same |  |
| Any Sensor | 190 | Sensor reading | Same |  |
| Auto-Sync | 135 | Auto-sync | Same |  |
| BT Connected | 3 | Bluetooth device connected | Same |  |
| BT Near | 4 | Bluetooth device nearby | Better. iBeacon ids and signal limits | Major Device Class, Standard Devices, Low-Energy (LE) Devices, Unpaired Devices, Toggle BlueTooth |
| BT Status | 2 | Bluetooth | Same |  |
| Battery Level | 140 | Battery level | Same |  |
| Battery Temperature | 141 | Battery temperature | Same |  |
| Calendar Entry | 5 | Calendar event | Same |  |
| Call | 40 | Call | Same |  |
| Cell Near | 7 | Near a mobile tower | Same |  |
| Custom Setting | 186 | System setting | Same |  |
| Dark Mode | 188 | Dark theme | Same |  |
| Device Idle | 16 | Phone idle | Same |  |
| Display Orientation | 122 | Screen orientation | Same |  |
| Display State | 123 | Screen | Same |  |
| Docked | 80 | Docked | Same |  |
| Dreaming | 175 | Screen saver | Same |  |
| Ethernet Connect | 161 | Ethernet connected | Same |  |
| HDMI Plugged | 12 | External screen | Same |  |
| Headset Plugged | 30 | Wired headphones | Same |  |
| Heart Rate | 182 | Heart rate | Same |  |
| Humidity | 185 | Humidity | Same |  |
| Keyboard Out | 50 | Physical keyboard | Same |  |
| Light Level | 103 | Light level | Limited. Measured in lux, not percent |  |
| Magnetic Field | 106 | Magnetic field | Same |  |
| Matter Light (Experimental) | 193 |  | Left out. Matter needs Google's home service. Use the MQTT message trigger, or Home Assistant through HTTP request |  |
| Media Button | 105 | Media button held | Same | Held Down, Grab, Stop Event |
| Missed Call | 107 | Unseen missed call | Same |  |
| Mobile Network | 110 | Mobile data connected | Same |  |
| NFC Status | 195 | NFC | Same |  |
| Orientation | 120 | Phone position | Same |  |
| Pen Menu | 149 | Stylus menu open | Limited. Samsung phones only, through the accessibility service |  |
| Pen Out | 148 | Stylus out | Limited. Samsung phones only |  |
| Plugin | 1000 | Plugin state | Same |  |
| Power | 10 | Charging | Same |  |
| Power Save Mode | 14 | Battery Saver | Same |  |
| Pressure | 104 | Air pressure | Same |  |
| Profile Active | 142 | Another flow is active | Same |  |
| Proximity Sensor | 125 | Something is close | Same |  |
| Shizuku Available | 198 | Shell access ready | Same |  |
| Signal Strength | 145 | Mobile signal | Same |  |
| Sleeping | 192 | Probably asleep | Limited. Flowrivo's own estimate, not Google's | Minimum Confidence |
| Task Running | 143 | A task is running | Same |  |
| Temperature | 180 | Air temperature | Same |  |
| USB Connected | 150 | USB connected | Same |  |
| Unread Text | 147 | Unread text | Same |  |
| VPN Connected | 136 | VPN connected | Same | Check After Screen Unlock |
| Variable Value | 165 | Variable is | Same |  |
| Wifi Connected | 160 | Wi-Fi connected | Same | Check After Screen Unlock |
| Wifi Near | 170 | Wi-Fi in range | Limited. Android limits background scans | Toggle Wifi |
| Work Profile | 194 | Work profile on | Same |  |

## Importing

129 action codes, 9 events and 5 states have their own translation. The rest line up by argument position, which a test checks. Steps that would do something else than before arrive switched off, with the reason in the task's note.

### Built-in variables

| Original | Flowrivo |
|---|---|
| %CODUR | %CDUR |
| %KEYG | %LOCKED. In conditions, on becomes true, off becomes false |
| %LOCN | %LOC |
| %LOCNACC | %LOCACC |
| %LOCNTMS | %LOCTMS |
| %MUTED | %MIC. In conditions, on becomes true, off becomes false |
| %NIGHT | %DARK |
| %SILENT | %RINGER. In conditions, off becomes sound, on becomes silent |
| %FOTO | Set by an extra step after the action that made it |
| %HTTPD | Set by an extra step after the action that made it |
| %HTTPL | Set by an extra step after the action that made it |
| %HTTPR | Set by an extra step after the action that made it |
| %VOICE | Set by an extra step after the action that made it |
| %CALDESCR | Not available. Use the Calendar event trigger's %cal_description |
| %CALLOC | Not available. Use the Calendar event trigger's %cal_location |
| %CALS | Not available. Get events lists calendars |
| %CALTITLE | Not available. Use the Calendar event trigger's %cal_title |
| %CELLSRV | Not available. Use Phone and SIM info |
| %CODATE | Not available. Use Read call history |
| %CONAME | Not available. Use Find contact with %CONUM |
| %COTIME | Not available. Use Read call history |
| %CPUFREQ | Not available. Read it with Shell command |
| %CPUGOV | Not available. Read it with Shell command |
| %DEVTID | Not available. Android no longer lets apps read it |
| %ECC | Not available. Android has no general way to read email |
| %EDATE | Not available. Use %DATE when the email arrives |
| %EFROM | Not available. Use the K-9 Mail trigger's %mail_from |
| %ESUBJ | Not available. Use the K-9 Mail trigger's %mail_subject |
| %ETIME | Not available. Use %TIME when the email arrives |
| %HEART | Not available. Use Read sensor |
| %HUMIDITY | Not available. Use Read sensor |
| %IMETHOD | Not available. Use Keyboard info |
| %LAPP | Not available. Use the App changed trigger's %app_before |
| %MFIELD | Not available. Use Read sensor |
| %MMSRS | Not available. Picture message subjects aren't available |
| %NTITLE | Not available. Use the Notification trigger's %ntitle |
| %PNUM | Not available. Phones rarely know their own number |
| %PRESSURE | Not available. Use Read sensor |
| %ROOT | Not available. Use Phone details |
| %SIMNUM | Not available. Android no longer lets apps read it |
| %SIMSTATE | Not available. Use Phone and SIM info |
| %SPEECH | Not available. Store the text in a variable before Say |
| %TEMP | Not available. Use Read sensor |
| %TETHER | Not available. Use Network info |
| %WIMAX | Not available. WiMAX no longer exists |
