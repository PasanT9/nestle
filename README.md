# Nestle

A landscape smart home dashboard for a Samsung Galaxy tablet that controls Tuya smart plugs and, optionally, a
Xiaomi robot vacuum.

- `android/` is the app (Kotlin, Jetpack Compose, Material 3).
- `backend/` is a small Go server. It alone holds the Tuya client secret and the vacuum token, and is the only
  part that talks to Tuya or the vacuum.
- The backend can run on the tablet itself, so no computer or cloud server is needed.

The app starts in **demo mode** with three simulated plugs, so you can try it without any of the Tuya setup below.

## Build and install the app

You need JDK 17 or 21 and the Android SDK (platform 37.2, build tools 36). Point Gradle at the SDK in
`android/local.properties`, for example `sdk.dir=/opt/homebrew/share/android-commandlinetools`.

```sh
cd android
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
./gradlew :app:assembleDebug
```

The APK is `android/app/build/outputs/apk/debug/app-debug.apk`. It is signed with a debug key, which is fine
for your own tablet but not for distribution.

### Install over USB

1. On the tablet, open **Settings > About tablet > Software information** and tap **Build number** seven times.
2. Turn on **Settings > Developer options > USB debugging**.
3. Connect the cable and accept the "Allow USB debugging?" prompt.
4. Run `./gradlew :app:installDebug`.

If debugging is greyed out, turn off **Settings > Security and privacy > Auto Blocker** while installing.

### Install without a cable

Copy the APK to the tablet, open it in **My Files**, and allow that app to install unknown apps when asked.
Auto Blocker can block this too.

## Using the app

The home screen offers **Utilities** (every plug, **All on** and **All off**) and **Rooms** (create,
rename and delete rooms, and choose which plugs are in each). Names, rooms and icons stay on the tablet.

A newly paired plug appears on its own once the backend can see it. The **+** button names it and puts it in a
room. The app cannot pair new hardware: pair the plug in
Smart Life first, then in the Tuya console under **Devices > All Devices** change its permission from **Read**
to **Controllable**. The free plan limits how many devices can be controllable.

## Running the backend on the tablet

This is free and needs no other machine. You need a computer once, to install it. Do [Set up Tuya](#set-up-tuya)
first, then:

1. Install [Termux](https://f-droid.org/packages/com.termux/) and
   [Termux:Boot](https://f-droid.org/packages/com.termux.boot/) from F-Droid, and open each once.
2. Fill in `backend/.env` as described in [Run the backend](#run-the-backend-on-a-computer).
3. Connect the tablet by USB, unlock it, and run:

   ```sh
   backend/termux/deploy.sh     # installs Go in Termux and builds the backend there
   backend/termux/send-env.sh   # copies backend/.env into Termux and starts the backend
   ```

4. In the app open **Settings**, turn off demo mode, enter `127.0.0.1:8090` and your `NESTLE_TOKEN`, then
   **Save connection** and **Test connection**. To avoid typing the token, tap the token field and run
   `backend/termux/type-token.sh`.
5. In Android settings, turn off battery optimisation for Termux and Termux:Boot (on Samsung, also add them to
   **Never sleeping apps**). Unlock the tablet once after a reboot.

Run `deploy.sh` again to update the backend. The scripts use `adb` from your `PATH`; set `ADB` to override.

## Use it from your phone

The backend also serves a web page with your plugs and the vacuum. It shows the names from your Tuya app; rooms,
names and icons set on the tablet stay on the tablet.

1. Install [Tailscale](https://tailscale.com/) on the tablet and the phone, and sign in to the same account.
2. Set `TAILSCALE=on` in `backend/.env`, then run `backend/termux/deploy.sh` and `backend/termux/send-env.sh`.
3. On the phone, with Tailscale on, open `http://<tablet's Tailscale name>:8090` (your backend's port) in Safari.
4. Choose **Share > Add to Home Screen**, open it from there, and enter your `NESTLE_TOKEN` once.

The tablet must be on, online and running Tailscale. The page is plain HTTP inside Tailscale's encrypted link.

## Robot vacuum (optional)

Nestle can show a Xiaomi Robot Vacuum S40 Pro (`xiaomi.vacuum.ov71gl`) under **Utilities**, with its battery,
status, rooms, Start, Pause and Dock. Pick rooms before Start to clean only those, in that order. Every new
clean is vacuum then mop, strong suction, water level 3, careful route. The backend talks to it directly over Wi-Fi, so **the machine running the
backend must be on the same network**. Away from it, only the vacuum stops working, and no Tuya quota is used.

Set `VACUUM_ID` (the numeric device ID) and `VACUUM_TOKEN` in `backend/.env`. A tool such as
[Xiaomi Cloud Tokens Extractor](https://github.com/PiotrMachowski/Xiaomi-cloud-tokens-extractor) lists both.
It is third-party and signs in to your Xiaomi account. The vacuum is found automatically; `VACUUM_IP` is an
optional address to try first. If macOS's firewall blocks discovery when running on a Mac, set `VACUUM_IP`.

## Security

- On the tablet, keep `LISTEN_ADDR` on `127.0.0.1` so nothing else can reach the backend. With `TAILSCALE=on`
  it also accepts Tailscale addresses and hangs up on everything else, including your Wi-Fi. Every API request
  needs the access token. Some mobile carriers use the same address range as Tailscale, so on a tablet with
  mobile data the token is what keeps other subscribers out.
- The phone page keeps the token in the phone's browser storage. Use a screen lock, and if a phone is lost, remove
  it from Tailscale and make a new token.
- The Tuya secret and the token sit in Termux's private storage (`~/nestle/.env`, mode 600). Anyone who can
  unlock or take over the tablet may reach them. Use a screen lock.
- Turn **USB debugging** off when you have finished installing. A debug build lets a connected computer read
  the app's data.
- While `adb reverse` is active, the tablet-side port also answers on Wi-Fi. `send-env.sh` therefore serves
  your settings file only at a random path, once, and closes the port afterwards.
- Another app on the tablet that takes port 8090 before the backend starts would receive the token the app
  sends. Don't install apps you don't trust on the wall tablet.
- The vacuum token in the same `.env` lets anyone on your Wi-Fi control the vacuum. Keep it as private as the
  Tuya secret.
- If the token or secret may have leaked, make a new token, reset the Access Secret in the Tuya console, and
  run `send-env.sh` again (stop the old backend first).

## Set up Tuya

Console menu names change from time to time.

1. Sign up at <https://platform.tuya.com> and create a project under **Cloud > Development**, using the
   **Smart Home** development method. Choose the data center that matches the
   region your app account shows under **Me > settings > Account and Security**, which may not be the country
   you live in (a US or Canada account needs Western America). The free plan allows one data center.
2. In the project's **Service API** tab, make sure **IoT Core** and **Authorization Token Management**
   are subscribed.
3. Open **Devices > Link App Account > Add App Account** and scan the QR code with the Tuya Smart or
   Smart Life app that your plugs are already paired with.
4. Under **Devices > All Devices**, change each plug's permission from **Read** to **Controllable**.
5. Note the **Access ID** and **Access Secret** from the project overview, and the **UID** shown for the
   linked app account.

Data center addresses:

| Data center | `TUYA_BASE_URL` |
|---|---|
| India | `https://openapi.tuyain.com` |
| Central Europe | `https://openapi.tuyaeu.com` |
| Western Europe | `https://openapi-weaz.tuyaeu.com` |
| Western America | `https://openapi.tuyaus.com` |
| Eastern America | `https://openapi-ueaz.tuyaus.com` |
| China | `https://openapi.tuyacn.com` |
| Singapore | `https://openapi-sg.iotbing.com` |

The free Trial Edition is for personal and debugging use only and does not allow going over its allowance.
Check the expiry date of your IoT Core subscription in the console, and extend it before it lapses.

## Run the backend on a computer

Instead of the tablet, run it on a computer that stays on, on the same network as the tablet. It needs Go 1.27 or later.

```sh
cd backend
cp .env.example .env      # then fill it in; openssl rand -hex 32 makes NESTLE_TOKEN
# For a tablet to connect over your network, set LISTEN_ADDR=:8080 in .env.
chmod 600 .env
set -a; source .env; set +a
go run .
```

Then in the app open **Settings**, turn off demo mode, enter the backend address (for example
`192.168.1.20:8080`) and the same `NESTLE_TOKEN`, choose **Save connection**, then **Test connection**.
The token is stored encrypted with a key held in the Android Keystore.

**Network safety:** plain `http://` is accepted only for private addresses and `.local` names. Anyone on
your Wi-Fi who can capture traffic could read the token and switch your plugs. To prevent that, set
`TLS_CERT` and `TLS_KEY` to a certificate from a public certificate authority and use `https://`.
A self-signed certificate or your own CA will not work, because the app trusts only system authorities. Never expose port 8080 to
the internet.

## How API calls are spent

The [Trial Edition allowance](https://developer.tuya.com/en/docs/iot/membership-service?id=K9m8k45jwvg9j) is about
26,000 calls a month. While the dashboard is on screen the app re-reads states every 15 minutes, which is about
3,400 calls a month (13%) if it is never closed.

| Action | Tuya calls |
|---|---|
| Opening the app, refreshing or the 15-minute read | 1, and none if the states were read in the last 30 seconds (10 for a manual refresh) |
| Switching one plug | 2 or 3: the command, then one or two reads to confirm |
| All on or all off | one per online plug, plus 1 to confirm |
| Access token | 1 about every 2 hours of use |
| Plug capabilities | 1 per plug, once (cached in `data/specs.json`) |

The backend counts every attempt, including retries, and the app warns at 80% of `TUYA_MONTHLY_QUOTA`.
Delete `data/specs.json` and restart if a plug's capabilities change.

## Limits

- **No live updates.** Changes made in the Tuya app or with a plug's button can take up to 15 minutes to
  appear, unless you refresh. Tuya's message service could push them, but it is not implemented.
- **Power, not energy.** Cards show the current draw in watts for plugs that report it. There is no
  kilowatt-hour history.
- Only Tuya categories `cz`, `pc` and `kg` are listed. A power strip appears as its first socket.

## Tests

```sh
cd android && ./gradlew :app:testDebugUnitTest :app:lintDebug
cd backend && go vet ./... && go test -race ./...
```

The Android tests include the view model and the screens, drawn on the computer with Robolectric.
`scripts/integration-test.sh` runs the app's network client against the real backend with a fake Tuya and a
fake vacuum. None of these touch real devices or use any quota.

## License

[Apache License 2.0](LICENSE).
