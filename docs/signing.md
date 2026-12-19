# Signing release builds

Android only installs APKs that are signed. Debug builds are signed automatically with a
throwaway debug key, which is fine for your own testing. A **release** build should be
signed with your own key. Android only accepts an update if it is signed with the **same
key** as the installed copy, so create it once and keep it safe.

## 1. Create a keystore (once)

`keytool` comes with the JDK.

```bash
cd android
mkdir -p keystore
keytool -genkeypair -v \
  -keystore keystore/jbos-release.jks \
  -alias jbos \
  -keyalg RSA -keysize 4096 \
  -validity 10000
```

It asks for a keystore password and some name details; the details can be anything.
**Back up `jbos-release.jks` and the password somewhere safe**, such as a password
manager. If you lose them, you can't update the installed app without uninstalling it
first, which loses its data.

## 2. Create `keystore.properties`

```bash
cp keystore.properties.example keystore.properties
```

Then edit `android/keystore.properties`:

```properties
storeFile=keystore/jbos-release.jks   # relative to android/
storePassword=your-keystore-password
keyAlias=jbos
keyPassword=your-key-password          # same as storePassword unless you chose otherwise
```

Both `keystore.properties` and `*.jks` are in `.gitignore`. **Never commit them.**
Check with `git status` that they don't appear.

## 3. Build

```bash
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

`app/build.gradle.kts` reads `keystore.properties` if it exists. Without it, the release
build is produced as `app-release-unsigned.apk`, which can't be installed.

Install it with `adb install -r app/build/outputs/apk/release/app-release.apk`. The
release app (`dev.jbos.tv`) and the debug app (`dev.jbos.tv.debug`) are separate apps,
so each has its own login and catalog.
