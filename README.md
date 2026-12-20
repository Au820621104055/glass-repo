# Glass Home: a fast glass home screen for the iFFALCON 32S53

A replacement home screen for your iFFALCON 32S53 (Android TV 11, 1 GB RAM, 32-bit, 1366x768) with an
Apple-style frosted-glass look, plus a toolkit that safely finds and switches off background apps
and measures the result.

| Goal | What you get |
|---|---|
| Glass look | Frosted panels, translucent cards, gradient borders, focus lift. All pre-rendered, never blurred live |
| As smooth as stock or better | One wallpaper texture, one panel, about 10 cards. Focus animations touch only GPU layer properties. Checked with `tv bench` |
| Faster TV | Disable unneeded background apps (with undo) and replace the heavy stock launcher |
| More RAM | Not possible, but the tools free RAM that idle apps were holding |
| More storage | Disable or clear unused apps and caches |

## Folder map

```
tv.cmd                  Run the toolkit:  tv help
tools/tv.ps1            The toolkit (adb setup, install, clean-up, measurements)
tools/package-rules.csv Rules that pre-sort packages into SAFE / RISKY / KEEP / REVIEW
launcher/               Glass Home source (Kotlin + Jetpack Compose, no Material libraries)
tv-data/                Created by the tools: plan, undo log, snapshots, benchmarks
```

---

## Step 0: Prepare the TV (once)

1. **Settings > Device Preferences > About**: select **Build** 7 times. Developer options appear.
2. **Settings > Device Preferences > Developer options**: turn on **USB debugging**. If the list also has
   **Network debugging** or **ADB over network**, turn that on too.
3. **Settings > Network & Internet > (your Wi-Fi)**: note the TV's **IP address**.

## Step 1: Connect from this PC

Open a terminal in this folder:

```
tv connect 10.199.199.133   (your TV's IP; choose "Allow" and tick "Always allow" on the TV)
```

You don't need to install anything. When `adb.exe` isn't present, the toolkit uses its own small ADB
client (`tools\AdbLite.cs`), which Windows compiles on the fly. The client's private key is kept in
`tv-data\adbkey.xml`; keep that folder private. `tv setup` (which downloads Google's adb) is optional,
and is only needed for installing APKs and sending files (`tv install`, `tv wallpaper`).
`tv shell "<command>"` runs any command on the TV.

`tv connect` also runs `tv info`, which shows the model, RAM and storage, and runs the **home-screen
check** (which apps can be the home screen, and which one is the default).

## Step 2: Build the APK

**On an office laptop with company security software, use GitHub.** It builds the app on its own
servers, so nothing is built on the laptop:

1. Create a free account at github.com and a new **private** repository (for example `glass-home`).
2. Put this folder in it. The repository needs `launcher/` and `.github/workflows/build-apk.yml`.
   `.gitignore` keeps `tv-data/` (your TV's ADB key), `.toolchain/` and `dist/` out.
3. GitHub builds automatically (about 5 minutes). Open **Actions → latest run → Artifacts → GlassHome-apk**
   and download the zip to your Downloads folder.
4. Run `tv install`. It finds the zip in Downloads, unpacks it, and installs the app on the TV over Wi-Fi.

Every build is signed with the same key (`launcher/keystore/glasshome.jks`), so new versions install over
the old one. That's why the repository should be private.

Other options, on a computer where building is allowed:

- **Android Studio**: open the `launcher` folder, choose **Build Variants > release**, then
  **Build > Build App Bundle(s) / APK(s) > Build APK(s)**.
- **No Android Studio**: run `tv build`. It downloads a JDK 21, the Android SDK and Gradle into
  `.toolchain\` (about 1 GB with libraries), asks you to accept Google's SDK licence, and writes
  `dist\GlassHome.apk`. Your installed Java 26 is too new for the Android build tools, so the build uses
  its own JDK and leaves yours alone.

Always install the **release** build. Debug builds of Compose apps are several times slower.

## Step 3: Measure "before" (Phase 3 baseline)

```
tv measure before -Reboot                   (reboots, waits 2 min, snapshots RAM / storage / processes)
tv bench com.google.android.tvlauncher      (smoothness of the stock home screen; use the package tv info shows)
```

## Step 4: Install Glass Home (Phase 1)

```
tv install
```

This installs the app, pre-compiles it ahead of time (so it never stutters on first use) and makes it
the default home screen. Press **Home** on the remote.

- If the stock screen still comes back, run `tv install -DisableStock`. This switches the stock
  launcher off, logs the change, and refuses to run unless Glass Home is installed. Undo with
  `tv restore-home`.
- Run `tv bench` to get Glass Home's janky-frame percentage and RAM, and compare them with the stock numbers.

### Using it

| Remote | Action |
|---|---|
| OK | Open the app |
| Hold OK, or Menu | Options: Add to / Remove from Home, Move left or right, App info |
| Up | Voice search, Wi-Fi, Clean up and Settings buttons |
| Back | Close All apps or the options sheet |
| Home | Back to the first app |

- **Sidebar → Wallpaper** opens the background picker. The glass window steps aside so you see the
  background full-screen. You can choose:
  - **Blur:** Soft, Medium or Strong.
  - **Built-in:** Midnight (the default, near-black), Lounge, Aurora, Dusk, Ocean or Graphite.
  - **Your photos:** any picture in the TV's Pictures, Download or DCIM folders. Send them from your
    phone with the **Send Files to TV** app.

  Each choice applies immediately. Press **Back** when you're done.
- From this PC, `tv wallpaper C:\path\photo.jpg` sends a photo and selects it. A landscape photo works
  best. Glass Home blurs and darkens it once, then caches the result.
- The starting background photo, "living room", is by
  [Shixart1985](https://commons.wikimedia.org/wiki/File:Modern_living_room_with_stylish_furniture_and_a_view_of_the_outdoors_in_a_cozy_apartment_setting.jpg),
  licensed under [CC BY 2.0](https://creativecommons.org/licenses/by/2.0/). It's sent to the TV and isn't
  part of this repository.
- **All apps** (the last card in the row) lists everything installed. A white dot marks the apps pinned to Home.
- **Clean up** (the sparkle button at the top) shows free memory, free storage and the app cache size.
  - **Clean now** closes idle apps: the "cached" ones Android keeps in memory. The app on screen,
    music that's playing, voice search, casting and Google services keep running.
  - **Clear app cache too** (on by default) also deletes every app's cache files.
  - **Clean after the screensaver** (on by default) closes idle apps 3 seconds after the
    screensaver ends. Ambient mode leaves about 100 MB behind each time it runs. The sheet shows
    the last automatic clean.
  - This TCL TV ignores close-app and cache requests from ordinary apps. Glass Home therefore uses
    the TV's own debugging service, and the first time the TV asks **"Allow USB debugging?"** for
    Glass Home. Tick **Always allow from this computer** and choose **Allow**.
  - Glass Home only ever sends two commands through that connection: `am kill-all` and
    `pm trim-caches`.
  - To withdraw permission, go to **Settings → Device Preferences → Developer options → Revoke USB
    debugging authorizations**. This also revokes this PC; reconnect it with `tv connect`.
  - Expect apps that were closed or had their cache cleared to take a moment longer to open the
    next time.
- Picture and sound modes are in **Settings → Picture** and **Sound**. Both open TCL's quick panel.

## Step 5: Clean up background apps (Phase 2, AI-assisted)

```
tv inventory
```

This collects every package with its RAM use (from `dumpsys meminfo`), storage use, whether it has an
icon, and whether it is a system app. It then pre-sorts each package with `tools\package-rules.csv` and writes:

- `tv-data\plan.csv`: one row per package with `Verdict` and `Action`. Only SAFE background packages
  are pre-marked `DISABLE`. Apps with an icon, such as YouTube, are your decision.
- `tv-data\inventory.md`: a report for Claude, with the top RAM users and the REVIEW list.

Then ask Claude: **"Review tv-data/plan.csv. Classify every REVIEW row and fill in Action."** The REVIEW
rows include TCL/iFFALCON vendor apps, which are specific to this TV. Check the result, then run:

```
tv apply -DryRun     (shows what would change)
tv apply             (disables the DISABLE rows; every change is logged in tv-data\undo-log.csv)
tv tune              (optional: 0.5x animations and clear app caches; undo with tv tune revert)
```

Safety rails:

- `pm disable-user` only hides a package for your user. Nothing is deleted, and `tv undo` restores it.
- Android 11 still starts **persistent** system apps (such as TCL Safety Guard) even when they are
  disabled. For those, the toolkit removes the package for user 0 (`pm uninstall -k --user 0`). The APK
  stays in the system image, and `tv undo` restores it with `cmd package install-existing`. To apply
  this to apps you disabled earlier, run `tv fix-persistent`.
- Core packages are hard-blocked whatever the plan says: Play services, Play Store, system UI, Settings,
  installers, your keyboard, the setup wizard and WebView.
- KEEP rows are refused, and anything not marked SAFE asks for confirmation.
- Home-screen apps can only be switched off through `tv install -DisableStock`.

## Step 6: Measure "after"

```
tv measure after -Reboot
tv compare before after
```

The comparison shows RAM available, RAM used, swap, running processes and free storage. It also lists
which processes stopped running and which new ones started.

## Undo everything

```
tv undo                       re-enable every package the tools disabled (or: tv undo <package>)
tv tune revert                restore the animation speeds
tv restore-home uninstall     stock home screen back on and default, Glass Home removed
```

A factory reset also re-enables everything.

## Troubleshooting

- **Black screen or no home screen**: run `tv restore-home`. ADB keeps working without a home screen.
- **`tv connect` fails**: check that USB debugging is on, that the TV and PC are on the same network, and
  accept the prompt on the TV.
- **Stock launcher returns after a TV software update**: run `tv install -DisableStock` again.
- **Your own photo doesn't show up**: open Glass Home once, run `tv wallpaper` again, then press Home.
- **Build fails**: send the error to Claude.

## How the glass stays fast

- **No live blur.** The wallpaper is rendered once at 480x270 (photos at 640x360), softened with a stack
  blur, and stretched to full screen by the GPU. That is one texture draw per frame.
- **Frosted panels without blurring.** A second, tiny (192x108) heavily blurred copy is kept. Each glass
  panel draws the patch of it that sits behind the panel, so the panel looks frosted, but the cost is
  one textured rounded rectangle.
- **Focus effects use only layer properties.** Scale (1.10x), border brightness and shadow are driven by
  one 170 ms animation, read only in the draw and layer phases. A focus change causes no layout pass,
  and only the one card is redrawn.
- **Banners are rendered once** at the card's exact pixel size, on two low-priority threads, cached
  (8 MB cap) and uploaded to the GPU before first use. The cache is released if Android runs short of memory.
- **Small and pre-compiled.** Only Compose foundation is used (no Material libraries). R8 shrinks the
  release build, and `tv install` compiles the app ahead of time.
- **Quiet when hidden.** The clock wakes once a minute and only while the home screen is visible. There
  are no videos, animated backgrounds or content rows to poll.
- **The same layout on any screen.** The UI is designed on a 960x540 canvas and scaled to the TV's
  reported resolution and density.
