Standalone Java 8+ test for QRboardCursorMath. From project root:

```sh
javac -d /tmp/qrboard-tests java/src/com/android/inputmethod/latin/QrboardCursorMath.java tools/qrboard-tests/QrboardCursorMathTest.java
java -cp /tmp/qrboard-tests com.android.inputmethod.latin.QrboardCursorMathTest
```

These tests cover cursor/range math, not Android editor callbacks or DPAD rendering.

With Node.js, run `node tools/qrboard-tests/QrboardQrReconnectTest.js` to exercise the actual phone-page reconnect script against a mocked HTTP transport. Android BACK behavior still requires device testing.
