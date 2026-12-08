# SimpleX Chat — versi Ranupane

Fork pribadi SimpleX Chat milik Ranupane Rimba Argana, untuk chat pribadi lewat server relay
sendiri. Berbasis proyek upstream [simplex-chat/simplex-chat](https://github.com/simplex-chat/simplex-chat);
terima kasih untuk tim SimpleX.

## Perubahan

- Server pribadi dijadikan preset server bawaan app.
- Alamat server dan password-nya tidak ada di repo; diisi dari GitHub Secret saat build.

## Build

Setiap push ke `main` menjalankan GitHub Actions `android-ranupane`. Hasilnya APK Android
(arm64-v8a) yang ditandatangani keystore milik Ranupane, lalu dienkripsi sebelum disimpan
sebagai artifact karena berisi password server.

## Lisensi

Kode: [AGPL-3.0](LICENSE). Aset grafis mengikuti `assets/ASSETS_LICENSE.md`.
Lisensi dependensi pihak ketiga ada di `docs/dependencies/licences/`.
