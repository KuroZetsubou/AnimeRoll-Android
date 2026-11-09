# Adding a language to the Android app

1. Copy `app/src/main/res/values-it/strings.xml` to `app/src/main/res/values-<code>/strings.xml` (e.g. `values-fr`, `values-de`, `values-pt-rBR`) and translate the text of each `<string>`.
   Keep the `%s`, `%d`, `%1$s` placeholders exactly as they are. A string you leave out falls back to English (`app/src/main/res/values/strings.xml`).
2. Add `<locale android:name="<code>" />` to `app/src/main/res/xml/locales_config.xml` (use `pt-BR` style tags there).
3. Rebuild. The language appears in Profile → Language (and in the system's per-app language settings on Android 13+).

The server's own error messages are not translated yet.
Use "Server" (never "NAS") in texts.
