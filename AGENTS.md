# AGENTS.md — bubuLand

Panduan untuk coding agent (Claude Code / Codex) di repo ini.

## App
- Nama: **bubuLand**. `applicationId` = `id.web.encryptchat` (dari domain `encryptchat.web.id`). Build debug tetap `dev.kukerjain.chat.debug`.
- Namespace/package Kotlin tetap `chat.simplex.app`. Jangan rename package, class, atau nama file kode.
- Core = Haskell (`src/`). Jangan ubah protokol/logika core demi branding.
- URI protokol (`simplex:/…`, `simplexchat:`) dan format alamat server (`smp://`, `xftp://`) **harus tetap jalan**. Jangan hapus `<data android:scheme/host>` di `apps/multiplatform/android/src/main/AndroidManifest.xml`.

## Aturan tetap
- **Lisensi:** simpan `LICENSE` (AGPL-3.0) dan copyright notice di source. `PRIVACY.md` di-embed core (`src/Simplex/Chat/Operators.hs`); boleh diubah kata-katanya hanya kalau build tetap lolos.
- **Secret:** jangan pernah commit alamat/password server. Server diisi dari GitHub Secrets (`SIMPLEX_SMP_SERVER`, `SIMPLEX_XFTP_SERVER`) lewat `scripts/ranupane/inject-presets.py`. APK berisi password server → jangan publikasikan APK, jangan buat GitHub Release.
- **Commit:** author `Ranupane Rimba Argana <ranupaners@gmail.com>`, tanpa `Co-authored-by`/atribusi agent. Conventional Commits bahasa Indonesia: `tipe(scope): ringkasan imperatif ~50 char`, lowercase, tanpa titik di akhir, satu perubahan logis per commit, body jelaskan *kenapa*. (Tidak ada `COMMIT_GUIDE.md` di repo.)
- **Alur kerja:**
  1. Kerja di feature branch, push branch itu (jangan langsung ke `main`).
  2. Build **hanya** lewat GitHub Actions (`.github/workflows/android-ranupane.yml`, trigger push ke `main`/`feat/bubuland` atau `workflow_dispatch`). Jangan build di VPS.
  3. APK preview (artifact `.gpg`, 2 hari) di-decrypt, diverifikasi, lalu di-upload ke Drive privat.
  4. Merge ke `main` hanya setelah Ranupane setuju (tes visual/install).
- **CI check:** workflow gagal kalau APK `testOnly=true` dan kalau package/label bukan `id.web.encryptchat`/`bubuLand`. Pertahankan cek ini dan flag `-Pandroid.injected.testOnly=false`.
- Jangan hapus fitur yang ada; adaptasi/rebrand saja. Verifikasi build CI hijau sebelum bilang selesai.

## Tugas pertama: hapus branding SimpleX dari app Android
Scope: `apps/multiplatform` (Android + `commonMain` yang dipakai Android). iOS/desktop di luar scope.
Yang dibuang: merek, logo, link, ajakan donasi/support SimpleX, dan kata "SimpleX" di teks yang dilihat user → ganti "bubuLand" atau netral. Yang **tidak** disentuh: identifier kode, scheme URI, core.

Path di bawah relatif terhadap `apps/multiplatform/common/src/commonMain/` kecuali disebut lain.
Kalau ragu soal perilaku/fitur (mis. sembunyikan vs hapus entry UI), tanya Ranupane dulu.

### 1. Teks UI — string resources
- `moko-resources/base/strings.xml`: 140 baris menyebut "simplex" (case-insensitive), 111 entry yang **teksnya** berisi "SimpleX" (sisanya cuma nama key). Ganti teksnya, **jangan rename key** (dipakai kode & 40 locale).
- 40 locale lain (`moko-resources/<lang>/strings.xml`, mis. `in/` = Indonesia): ~2.780 entry berisi "SimpleX" → ganti semua, atau minimal `in/` dan `base/`.
- Contoh teks: `about_simplex_chat` "About SimpleX Chat", `thank_you_for_installing_simplex`, `why_simplex_is_built`, `simplex_service_notification_title` "SimpleX Chat service", `ntf_channel_messages`/`ntf_channel_calls`, "SimpleX Lock" (`chat_lock`, `la_*`, `auth_*`), "SimpleX link/address/name" (`simplex_link_*`, `simplex_address*`, `simplex_name*`), `theme_simplex` "SimpleX", `email_invite_subject/body`.
- Nama channel notifikasi hardcoded: `apps/multiplatform/android/src/main/java/chat/simplex/app/SimplexService.kt:310` "SimpleX Chat service", `CallService.kt:191` "SimpleX Chat call service".

### 2. Support / donasi / crowdfunding SimpleX
- Settings → Help & support (`views/usersettings/SettingsView.kt`, `HelpAndSupportView`): section "Contact" (Follow SimpleX Network News, Send questions and ideas, email `chat@simplex.chat`) dan section "Support the project" (`ContributeItem`, `RateAppItem` → Play Store `chat.simplex.app` baris ~276–290, `StarOnGithubItem` → github.com/simplex-chat). Section investasi (`invest_settings_title` "Own a part of SimpleX Chat", baris ~141–146).
- Banner chat list: `views/badges/SupportSimpleXBanner.kt` (dipakai `views/chatlist/ChatListView.kt` baris ~80 & ~1134), `views/chatlist/GetStakeBanner.kt` ("Invest in SimpleX Chat!", juga di `views/newchat/OnboardingCards.kt`).
- Badges: `views/badges/` (13 file), store `badges.simplex.chat` (`BadgeStore.kt`), link blog simplex.chat (`BadgesHowItWorksView.kt`). Sembunyikan entry UI; fitur badge terkait batas ukuran file → tanya dulu sebelum mengubah perilaku.
- What's New: `views/onboarding/WhatsNewView.kt` — 26 link blog simplex.chat, crowdfunding Wefunder (`WEFUNDER_URL` baris ~1092, `CrowdfundingLayout`, teks hardcoded "Own a part of SimpleX Chat" ~1256).

### 3. Logo / icon SimpleX
- Launcher icon: `apps/multiplatform/android/src/main/res/mipmap-*/icon*.png` + `mipmap-anydpi-v26/` (logo X SimpleX).
- Icon notifikasi: `apps/multiplatform/android/src/main/res/drawable-*/ntf_icon.png`, `ntf_service_icon.png`.
- Logo teks "SIMPLEX": `moko-resources/images/logo@4x.png`, `logo_light@4x.png` (dipakai `views/onboarding/SimpleXInfo.kt` ~177 dan info operator `model/SimpleXAPI.kt` ~4786).
- Lainnya: `moko-resources/images/ic_simplex*.{svg,png}` (Appearance ~73–78), `simplex_address*.svg` (UserAddressView ~293), `flux_logo*.png` (logo operator), `media-logos/simplex-symbol-*.svg` (repo root).
- Aset bubuLand baru belum ada → minta ke Ranupane, jangan bikin sendiri.

### 4. Onboarding & About
- `views/onboarding/SimpleXInfo.kt` (layar pertama onboarding + "About SimpleX Chat"): logo + "Why SimpleX is built", "Thank you for installing SimpleX Chat!", link ke developer SimpleX.
- Operator: `views/onboarding/ChooseServerOperators.kt`, `YourNetwork.kt`, `views/usersettings/networkAndServers/{NetworkAndServers,OperatorView}.kt`. Nama "SimpleX Chat"/"Flux" datang dari core `src/Simplex/Chat/Operators/Presets.hs` (`operatorSimpleXChat`, `operatorFlux`) dan deskripsi di `model/SimpleXAPI.kt` ~4781–4801.
  - Preset pribadi (`withRanupanePresets`) sudah **menonaktifkan** SimpleX Chat & Flux untuk instalasi baru, dan onboarding boleh selesai tanpa operator. Tapi operator tetap **tampil** (abu-abu) di daftar.
  - Menyembunyikan/menghapus operator dari daftar = ubah tampilan UI Kotlin; jangan ubah daftar server/logika preset di core. Tanya Ranupane dulu.

### 5. Link eksternal simplex.chat / github.com/simplex-chat
- ~60 URL unik (~68 kemunculan) di Kotlin `commonMain`/`androidMain`: `SettingsView.kt` (contact URIs `simplexTeamUri`, `simplexNewsUri` → channel resmi SimpleX di `smp6/smp18.simplex.im`), `WhatsNewView.kt`, `OperatorView.kt` (`defaultConditionsLink` → PRIVACY.md di GitHub upstream, ~712), `UserAddressLearnMore.kt`, `AddContactLearnMore.kt`, `SetSimplexNameView.kt` (simplex.domains), `IncognitoView.kt`, `RTCServers.kt`, `badges/`.
- Link "Learn more" ke dokumentasi: hapus/sembunyikan tombolnya atau ganti netral. Link ke channel/kontak resmi SimpleX: tanya Ranupane.

### Selesai kalau
- Tidak ada teks/logo "SimpleX" yang terlihat user di Android (kecuali identifier kode, scheme `simplex:/`, format server, LICENSE/copyright).
- Package `id.web.encryptchat`, label `bubuLand`, `testOnly=false`, link undangan tetap bisa dibuka.
- Build CI `android-ranupane` hijau, APK preview ada di Drive privat, belum di-merge ke `main`.
