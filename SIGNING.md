# Signing Complete Privacy so updates install over the old app

Android only installs an update over an app signed with the same key. Without a fixed key, each build gets a new throwaway key and the phone needs an uninstall before each update (which also clears the mic log).

Make the key once, on your own computer (needs Java's `keytool`):

```
keytool -genkeypair -keystore completeprivacy-release.jks -storetype PKCS12 -alias completeprivacy -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Complete Privacy"
base64 -w0 completeprivacy-release.jks > completeprivacy-release.b64
```

Then on GitHub: Settings → Secrets and variables → Actions → New repository secret, twice:

- `CP_KEYSTORE_B64`: the text inside `completeprivacy-release.b64`
- `CP_KEYSTORE_PASSWORD`: the password you typed for keytool

Keep `completeprivacy-release.jks` and its password somewhere safe and never commit them. If the key is lost, the next build needs one more uninstall.
