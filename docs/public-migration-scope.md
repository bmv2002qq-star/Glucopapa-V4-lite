# Public migration, first unit

Only source and synthetic verification code have been ported in this unit. This is not an app release. The new Action uses a standard public Linux runner and checks boot of a fresh API 36 emulator. It does not install an app, sign an APK, upload artifacts, access private sources, or reuse prior installed-app results.

The xDrip input checks are independent of the app, and are not yet integrated into a release build. Transferring the unified CORE into this tree is a separate unit.
