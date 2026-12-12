# Cara memakai panel

Panel ini **sudah jadi**. Tidak ada kode yang ditulis. Kamu menempelkan beberapa file,
mengisi satu JSON, dan menandatangani ulang APK.

---

## Isi paket

| File | Taruh di |
|---|---|
| `libbriandyy-arm64-v8a.so` | `lib/arm64-v8a/libbriandyy.so` |
| `libshadowhook-arm64-v8a.so` | `lib/arm64-v8a/libshadowhook.so` |
| `libbriandyy-armeabi-v7a.so` | `lib/armeabi-v7a/libbriandyy.so` |
| `libshadowhook-armeabi-v7a.so` | `lib/armeabi-v7a/libshadowhook.so` |
| `panel-1.dex`, `panel-2.dex`, ... | root APK, diganti nama |
| `profile-contoh.json` | contoh isi profil |
| `demo-test-target.apk` | aplikasi uji, bukan untuk disuntik |
| `CARA-PAKAI.md` | file ini |

Nama `.so` di paket diberi akhiran ABI. **Ganti namanya** saat menyalin:
`libbriandyy-arm64-v8a.so` → `libbriandyy.so`.

### Memilih ABI

Buka APK game dan lihat isi `lib/`. Pakai **folder yang sudah ada di game**:

- game punya `lib/arm64-v8a/` → pakai `.so` arm64-v8a
- game punya `lib/armeabi-v7a/` → pakai `.so` armeabi-v7a
- game punya **keduanya** → isi keduanya, panel otomatis ikut prosesnya

Jangan menaruh `.so` 32-bit di folder 64-bit atau sebaliknya — hasilnya
`UnsatisfiedLinkError`.

Dex panel tidak terikat ABI: satu set dex dipakai untuk 32 maupun 64 bit.

---

## Langkah

1. **Salin APK game.** Jangan sentuh yang asli.
2. Buka dengan MT Manager.
3. Masukkan dua `.so` ke folder `lib/<abi>/` yang sesuai, dengan nama tanpa akhiran ABI.
4. Ubah nama dex: `panel-1.dex` → `classes2.dex`, `panel-2.dex` → `classes3.dex`,
   dan seterusnya. **Jangan pernah menimpa `classes.dex`.**
5. Sunting `AndroidManifest.xml`, di dalam `<application>` tambahkan:

```xml
<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE"/>

<service
    android:name="dev.overlaykit.panel.PanelService"
    android:exported="false"
    android:foregroundServiceType="specialUse">
    <property
        android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
        android:value="Game menu" />
</service>
```

6. **Panggil panel dari game.** Cari `MainActivity` game, tambahkan di `onCreate`:

```smali
invoke-static {p0}, Ldev/overlaykit/panel/PanelLauncher;->start(Landroid/content/Context;)Ljava/lang/String;
```

   Atau lewat Java: `PanelLauncher.start(this);`

7. Tanda tangani ulang APK.
8. Pasang, buka game, izinkan **Display over other apps** saat diminta,
   tekan pemicu lagi.

---

## Profil

Dibuat otomatis saat pertama dijalankan di:

```
/sdcard/Android/data/<paket-game>/files/profile.json
```

Bentuknya:

```json
{
  "title": "Menu",
  "target": { "lib": "libil2cpp.so" },
  "features": [
    { "id": "god", "label": "God Mode", "type": "toggle", "rva": "0x9A7FA80", "value": 9999 },
    { "id": "hp",  "label": "Set HP",   "type": "number", "symbol": "Player_Health", "min": 0, "max": 99999, "value": 100 }
  ]
}
```

| Kunci | Arti |
|---|---|
| `title` | Judul panel |
| `target.lib` | Nama library sasaran |
| `features[].id` | Nama unik, juga jadi id patch |
| `features[].label` | Teks yang tampil |
| `features[].type` | `toggle`, `number`, `text`, `button`, atau `hook` |
| `features[].format` | `int` (bawaan), `bool`, `float`, `double`, `string` |
| `features[].size` | Panjang tulis. Bawaan: toggle/hook 1, text 32, lainnya 4 |
| `features[].symbol` | Simbol dinamis sasaran |
| `features[].rva` | Offset manual dari dasar library, mis. `"0x9A7FA80"` |
| `features[].value` | Nilai saat toggle ON, atau nilai balik untuk `hook` |
| `features[].text` | Isi awal untuk `text` |
| `features[].mode` | Khusus `hook`: `return`, `block`, atau `count` |

`rva` didahulukan daripada `symbol`. Pakai `rva` kalau game tidak punya simbol
(di-strip). Angka itu **relatif terhadap dasar library**, bukan alamat absolut —
persis angka yang keluar dari dumper seperti Il2CppDumper.

### Contoh tiap tipe

```json
{ "id": "god",   "label": "God Mode", "type": "toggle", "rva": "0x9A7FA80", "value": 9999 }
{ "id": "speed", "label": "Speed",    "type": "number", "format": "float",  "rva": "0x9A7FB00", "value": 2 }
{ "id": "gold",  "label": "Gold",     "type": "number", "format": "double", "rva": "0x9A7FB08", "value": 5000 }
{ "id": "nick",  "label": "Nickname", "type": "text",   "size": 32, "rva": "0x9A7FC00", "text": "briandyy" }
{ "id": "coins", "label": "Give 1k",  "type": "button", "rva": "0x9A7FD00" }
{ "id": "vip",   "label": "VIP",      "type": "hook", "mode": "return", "value": 1, "size": 1, "rva": "0x18D5480" }
```

- `float`/`double` menulis 4/8 byte IEEE little-endian.
- `string` menulis UTF-8 ke buffer tetap sepanjang `size`, diakhiri nol.
- `button` memanggil fungsi tanpa argumen di alamat itu (fungsi `void()`).

Setelah mengubah JSON, **tutup dan buka lagi panelnya** supaya terbaca ulang.

---

## Hook

`toggle` dan `number` menulis data. Kalau sasarannya **kode**, atau nilainya
dihitung ulang tiap frame, pakai `type: "hook"`. Hook melewati fungsi asli dan
mengembalikan nilai yang kamu tentukan. Fitur ini tampil sebagai toggle:
nyalakan = hook terpasang, matikan = dilepas.

| `mode` | Akibat |
|---|---|
| `return` | mengembalikan `value` |
| `block` | mengembalikan 0 |
| `count` | hanya menghitung panggilan |

`size` adalah lebar nilai balik: `1` untuk fungsi `bool`, `4` untuk `int`,
`8` untuk pointer atau `long`. Contoh sasaran yang cocok: `IsVip`, `IsPremium`,
`HasUnlocked`, `CanAfford`, getter jumlah.

Yang belum didukung: nilai balik `float`/`double`, dan fungsi asli tidak pernah
dijalankan (jadi hook selalu menggantikan, bukan membungkus).

---

## Membaca status

Judul panel menunjukkan jumlah kontrol atau jumlah yang gagal di-resolve.
Kalau ada `unresolved`, periksa `symbol`/`rva` dan pastikan alamatnya benar.

Saat fitur ditekan, barisnya menampilkan status:

| Status | Artinya |
|---|---|
| `ok` | tertulis |
| `mismatch` | alamat bergeser |
| `read_failed` | tidak bisa dibaca |
| `write_failed` | halaman dilindungi |
| `unresolved` | simbol/offset tidak ketemu |

---

## Batasan

- **ARM saja** (arm64-v8a dan armeabi-v7a), tanpa x86.
- Hanya `toggle`, `number`, `text`, `button`, `hook`.
- `string` hanya untuk buffer tetap (array `char`), belum untuk pointer `char*`.
- `button` memanggil fungsi tanpa argumen dan berjalan di thread UI.
- Hook hanya untuk nilai balik bilangan bulat; `float`/`double` belum.
- Hanya simbol dinamis atau offset manual. Alamat absolut berubah tiap proses.
- Panel hidup di proses game, jadi game harus memanggil `PanelLauncher.start`.
