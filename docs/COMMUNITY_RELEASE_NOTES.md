## Gboard 18.8.3 Community migration

Supported APK: `18.8.3.1022711984-release-arm64-v8a` (version code 176125038). This release integrates the migration and the follow-up visual and toolbar fixes (PRs #46 and #47).

- Preserves Community native editing actions, bounded per-field Undo/Redo, contextual favorites and native clipboard search.
- Adds the configurable Second Toolbar with fixed collapse/expand controls, pin state and drag-and-drop button editing, plus Snippets & Scripts.
- Integrates Backup & Restore, clipboard selection and layout improvements, keyboard controls, dictionary/model settings and upstream feature adaptations.
- Corrects clipboard card and suggestion-chip appearance, clipboard header control styling, the Select All glyph, and Frosted Glass geometry when adjusting transparency.
- Updates version-specific bindings and Android manifest handling, including the LAN FTP process declaration and package-rename provider authorities.

Device validation of the integrated build was reported complete by the maintainer on Galaxy S25 Ultra (Android 17 / One UI 9). Web Clipboard was not exercised in the recorded validation. CI #128 passed on the integrated code.

For an in-place upgrade of an existing Community installation, use the exact supported APK, keep Package Rename enabled if the old package is `dev.jason.com.google.android.inputmethod.latin`, and use the same Morphe signing key. Back up existing data and the signing key before updating. Do not uninstall the existing keyboard to resolve a package or signature mismatch.

The 18.0.3 checkpoint remains available separately; do not apply this version-specific bundle to an unsupported Gboard version.
