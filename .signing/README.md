# Release signing

`release.p12.enc` is the Flix release keystore (PKCS12, alias `flix`, RSA 4096, valid to 2056),
encrypted with AES-256-CBC + PBKDF2 (600k iterations). It is useless without the password.

The **APK Workshop** workflow decrypts it into the runner's temp dir with the `KEYSTORE_PASSWORD`
repository secret, signs, then deletes it.

Release cert SHA-256: `2A:37:8D:36:D9:7B:11:77:ED:D4:79:AF:CC:2C:36:34:AA:2F:8A:6C:E4:91:D7:EA:87:28:27:FA:D4:6A:F7:44`

Decrypt locally (keep the password out of shell history):

```bash
openssl enc -d -aes-256-cbc -pbkdf2 -iter 600000 -in .signing/release.p12.enc -out release.p12
```

Never lose this key: Android only installs updates signed with the same certificate.
