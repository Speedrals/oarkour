# Gift Parkour (tahap 1) - Minecraft Java 26.2, Fabric

## Build jar lewat GitHub
1. Buat repository, unggah seluruh isi folder ini, termasuk folder `.github`.
2. Buka tab Actions, tunggu build selesai, unduh `giftparkour-jar`, lalu ekstrak.

Di PC sendiri: pasang JDK 25 dan Gradle 9.5.1, jalankan `gradle build`, hasilnya di `build/libs`.

## Pasang
Pasang Fabric Loader untuk 26.2, lalu taruh Fabric API dan jar mod di folder `mods`.

## Main
Pakai dunia singleplayer dengan cheats aktif.
- `/gp set 0` di titik awal, `/gp set 1`, `/gp set 2`, ... di tiap checkpoint.
  Checkpoint tertinggi yang berurutan adalah finish.
  Posisi tersimpan untuk semua dunia: set ulang kalau ganti map.
- `/gp start` mulai, `/gp pause` jeda/lanjut aksi.
- `/gp test <aksi> [nilai]`: hit, gust, explode, nausea, slow, jump, levitate, up, down, reset, shield, break.

## TikTok
Perlu Node.js 20+. Di folder `connector`: `npm install`, lalu `node index.js usernamemu` saat kamu LIVE.
Atur gift di `rules.json` (nama gift harus sama dengan yang muncul di konsol).
Konektor ini tidak resmi dan memakai server pihak ketiga, jadi bisa berhenti bekerja sewaktu-waktu.
