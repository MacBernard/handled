Handled app icon pack (locked design, Dec 3 2026)
Colours (sampled from the approved concept):
  background #16253B   calendar cream #F6E4BF   check sage #8AA97A

What is here
- handled_icon.svg              master vector (1024 design space, mask-free, opens anywhere)
- ic_launcher_master.png        1024x1024 master render
- ic_launcher_playstore.png     512x512 Google Play listing asset
- res/mipmap-*                  launcher PNGs at every density: ic_launcher, ic_launcher_round,
                                ic_launcher_foreground, ic_launcher_background, ic_launcher_monochrome
- res/mipmap-anydpi-v26/*.xml   adaptive icon definitions (incl. Android 13+ themed icons)

Install (Android Studio)
1. Copy the res/ folder contents over app/src/main/res/ (replace same names, keep the rest).
2. The anydpi-v26 XML takes over on Android 8+; the PNGs serve older devices.
3. Never hand-edit the PNGs; if the mark ever changes, change handled_icon.svg and re-render.

Antigravity does not need to design the icon: this pack is final artwork.
