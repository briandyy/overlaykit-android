# Cara memakai panel

Panel ini **sudah jadi**. Tidak ada kode yang ditulis. Kamu menempelkan beberapa file,
mengisi satu JSON, dan menandatangani ulang APK.

---

## Isi paket

| File | Taruh di |
|---|---|
| `libbriandyy-arm64-v8a.so` | `lib/arm64-v8a/libbriandyy.so` |
| `libshadowhook-arm64-v8a.so` | `lib/arm64-v8a/libshadowhook.so` |
| `panel-1.dex`, `panel-2.dex`, ... | root APK, diganti nama |
| `profile-contoh.json` | contoh isi profil |
| `demo-test-target.apk` | aplikasi uji, bukan untuk disuntik |
| `CARA-PAKAI.md` | file ini |

Nama `.so` di paket diberi akhiran ABI. **Ganti namanya** saat menyalin:
`libbriandyy-arm64-v8a.so` → `libbriandyy.so`.

---

## Langkah

1. **Salin APK game.** Jangan sentuh yang asli.
2. Buka dengan MT Manager.
3. Masukkan dua `.so` ke `lib/arm64-v8a/` dengan nama tanpa akhiran ABI.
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
    { "id": "god", "label": "God Mode", "type": "toggle", "symbol": "Player_Health", "value": 9999 },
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
| `features[].type` | `toggle` atau `number` |
| `features[].symbol` | Simbol dinamis sasaran |
| `features[].value` | Nilai saat toggle ON |
| `features[].size` | Panjang tulis, bawaan 4 |

Setelah mengubah JSON, **tutup dan buka lagi panelnya** supaya terbaca ulang.

---

## Membaca status

Judul panel menunjukkan jumlah kontrol atau jumlah yang gagal di-resolve.
Kalau ada `unresolved`, periksa `symbol` dan pastikan library-nya memang punya
simbol itu:

```bash
readelf --dyn-syms -W lib/arm64-v8a/libil2cpp.so | grep NamaSimbol
```

Saat fitur ditekan, barisnya menampilkan status:

| Status | Artinya |
|---|---|
| `ok` | tertulis |
| `mismatch` | alamat bergeser |
| `read_failed` | tidak bisa dibaca |
| `write_failed` | halaman dilindungi |
| `unresolved` | simbol tidak ketemu |

---

## Batasan

- **ARM saja**, tanpa x86.
- Hanya **toggle** dan **angka**. Fitur khusus (autopilot, hook) perlu adapter sendiri.
- Hanya **simbol dinamis**. Game yang di-strip butuh resolver RVA lebih dulu.
- Panel hidup di proses game, jadi game harus memanggil `PanelLauncher.start`.
