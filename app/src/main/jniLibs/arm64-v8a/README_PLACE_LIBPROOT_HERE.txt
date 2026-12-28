Place your compiled ARM64 Android `proot` binary here and rename it to:
libproot.so

Why `libproot.so`?
Android extracts files named `lib*.so` inside `jniLibs/arm64-v8a/` into the app's
executable `nativeLibraryDir`, allowing the app to run `proot` without root and
without violating Android 10+ W^X (no-exec app data directory) restrictions.
