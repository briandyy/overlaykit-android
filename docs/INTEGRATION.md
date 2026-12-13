# Integrasi lengkap (A–Z)

Panduan ini ditulis supaya **manusia atau AI** bisa memasang OverlayKit + engine
ke sebuah game tanpa menebak. Baca berurutan. Jangan lompat ke bagian 7.

---

## 0. Apa yang dibangun di sini

Tiga lapisan, terpisah tegas:

| Lapisan | Isi | Perlu diubah per game? |
|---|---|---|
| **Panel** (OverlayKit) | Jendela melayang, toggle, input angka, tema | Tidak |
| **Engine** (`libbriandyy.so`) | Baca/tulis memori, hook, cari simbol | **Tidak, byte-identik** |
| **Host** (kelas + manifest di APK game) | Menyambung panel ke engine, membaca profil | **Ya, sekali per game** |

Engine generik. Yang ditulis per game hanya *adapter*: kode kecil yang tahu
fitur apa yang dipamerkan dan ke alamat mana menulis.

---

## 1. Prasyarat

- **ABI**: `arm64-v8a` dan/atau `armeabi-v7a`. Tidak ada x86 (ShadowHook).
- **Android** 8+ untuk panel; 10+ untuk `LiveMemory` (butuh `mprotect` RW).
- **Tanpa root.** Engine hidup di dalam proses game, bukan di proses terpisah.
- Alat: MT Manager (dekompilasi, sunting manifest, tanda tangan).
- Build: GitLab CI (lihat bagian 4). GitHub Actions **nonaktif**.

> Konsekuensi penting: karena tanpa root, engine **harus** disuntikkan ke APK
game. Satu `.so` melayani semua game, tetapi setiap APK game tetap harus
melalui proses suntik + tanda tangan ulang.

---

## 2. Anatomi yang sudah ada

```
engine/src/main/cpp/
  core/memory.h          antarmuka IMemory (read/write/size)
  core/operations.cpp    registry patch: apply/revert/state
  core/elf.cpp           parser ELF (cari simbol di file)
  core/hook.cpp          registry hook: add/remove/count
  platform/module.cpp    base modul via dl_iterate_phdr
  platform/live_memory   IMemory untuk memori proses nyata
  platform/hook.cpp      pemasangan hook lewat ShadowHook
  native_bridge.cpp      JNI: moduleBase, read, patchApply, patchRevert, patchState, call
  native_profile.cpp     JNI: resolveSymbol(modul, simbol)
  native_hook.cpp        JNI: hookInstall/Remove/Count/Reset
```

Status patch (dikembalikan `patchApply`):

| Nama | Arti |
|---|---|
| `OK` | berhasil, patch aktif |
| `MISMATCH` | alamat valid, isi 4 byte bukan yang diharapkan |
| `INVALID_RANGE` | alamat di luar ruang alamat |
| `WRITE_FAILED` | `mprotect`/penulisan ditolak |
| `UNAVAILABLE` | engine belum dimuat |
| `INVALID_INPUT` | argumen salah |

---

## 3. Profil

Lokasi, berurutan:

1. `/sdcard/Android/data/<paket-game>/files/profile.json` — yang diedit manusia
2. folder internal aplikasi — cadangan
3. `assets/profile.json` di APK — cadangan terakhir, read-only

Kalau tidak ada satu pun, kode host menulis contoh ke lokasi 1.

Bentuk:

```json
{
  "target": { "lib": "libil2cpp.so", "symbol": "NamaSimbol" },
  "feature": { "id": "god", "value": 100 }
}
```

Aturan:

- `lib` dicari lewat nama dasar di daftar modul termuat.
- `symbol` harus **simbol dinamis** (ada di `.dynsym`); `rva` dipakai kalau game
  di-strip. `rva` didahulukan daripada `symbol`.
- `value` adalah bilangan bulat; panjang tulis mengikuti tipe sasaran.
- Profil **tidak** ditimpa aplikasi bila sudah ada.

---

## 4. Build

Sumber kebenaran: GitLab. CI otomatis pada setiap push ke `main`.

```bash
git clone https://gitlab.com/briandyy/overlaykit-android.git
cd overlaykit-android
# sunting
 git add -A && git commit -m "..." && git push
```

CI menjalankan `:engine:assembleRelease` dan `:test-target:assembleDebug`,
lalu menerbitkan artefak:

- `out/libbriandyy-arm64-v8a.so`
- `out/libbriandyy-arm64-v8a.so.b64`
- `out/test-target.apk`

Unduh lewat **job → Browse → out/**. GitHub Actions jangan diaktifkan sampai
penagihan akun beres; folder `.github/workflows-disabled/` sengaja diberi nama
itu supaya tidak terpicu.

---

## 5. Menyiapkan APK game

1. Salin APK game ke folder kerja. Jangan sentuh aslinya.
2. Buka dengan MT Manager, pilih **ZIP / decompile resources**.
3. Buat `lib/arm64-v8a/` bila belum ada. Masukkan:
   - `libbriandyy.so`
   - `libshadowhook.so` (dari artefak build engine)
4. Tambahkan kelas panel + host sebagai dex tambahan:
   `classes2.dex`, `classes3.dex`, dan seterusnya (jangan menimpa `classes.dex`).
5. Sunting `AndroidManifest.xml`, tambahkan:

```xml
<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE"/>

<service
    android:name="<paket>.GameOverlay"
    android:exported="false"
    android:foregroundServiceType="specialUse">
    <property
        android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
        android:value="overlay menu"/>
</service>
```

6. Jalankan service itu dari `Application.onCreate` atau `Activity.onCreate`
game, setelah `System.loadLibrary("briandyy")`.
7. Tanda tangani ulang APK. Tanpa tanda tangan baru, instalasi ditolak.

---

## 6. Menulis adapter

Adapter adalah satu-satunya kode yang unik per game. Warisi
`EngineAdapter`, pamerkan fitur di `onBuildOverlay`, dan tulis ke alamat.

```kotlin
class GameOverlay : OverlayHostService() {
    override fun createAdapter(): EngineAdapter = Adapter()

    override fun onBuildOverlay(sdk: OverlaySdk) {
        val panel = sdk.window(id = "main", title = "Menu") {}
        val section = panel.tab("stats", "Stats").section("hp", "Health")
        section.toggle("god", "God Mode", default = false)
        section.numberInput("set", "Set health", min = 0, max = 9999, default = 100)
    }
}

internal class Adapter : EngineAdapter {
    override val displayName = "Game"
    override val isSimulated = false
    private var listener: EngineListener? = null

    override fun connect(listener: EngineListener) {
        this.listener = listener
        listener.onConnectionChanged(Profile.address != 0L)
        requestSnapshot()
    }

    override fun disconnect() { listener = null }

    override fun capabilities(): Map<String, Capability> =
        mapOf("god" to Capability(Availability.AVAILABLE),
              "set" to Capability(Availability.AVAILABLE))

    override fun requestSnapshot() {
        listener?.onSnapshot(mapOf("god" to godEnabled(), "set" to read().toDouble()))
    }

    override fun submit(request: ChangeRequest) {
        val status = when (request.featureId) {
            "god" -> if (request.value == true)
                NativeEngine.nativePatchApply("god", Profile.address, bytes(read()), bytes(Profile.value))
            else NativeEngine.nativePatchRevert("god")
            "set" -> NativeEngine.nativePatchApply("set", Profile.address,
                bytes(read()), bytes((request.value as Number).toInt()))
            else -> NativeEngine.INVALID_INPUT
        }
        listener?.onResponse(ChangeResponse(
            request.requestId, request.featureId,
            if (status == NativeEngine.OK) OpOutcome.COMPLETED else OpOutcome.FAILED,
            null, if (status == NativeEngine.OK) null else NativeEngine.nativeStatusName(status)
        ))
    }

    private fun bytes(v: Int) =
        ByteBuffer.allocate(4).order(ByteOrder.nativeOrder()).putInt(v).array()
}
```

Aturan adapter:

- Selalu baca nilai **sekarang** untuk `expected`, jangan hardcode.
- Satu `id` patch per fitur, dan selalu sediakan jalan `revert`.
- `submit` tidak boleh memblokir; tulis lalu lapor.
- Jangan memanggil engine dari thread UI untuk operasi berat.

---

## 7. Mencari sasaran

Ini bagian yang menentukan. Urutannya:

1. **Kenali engine game.** `libil2cpp.so` (Unity IL2CPP), `libmono*` (Mono),
   `libUE4.so` (Unreal), `libcocos*` (Cocos), `libflashplayer`/AIR (Flash).
2. **Dump.** IL2CPP: Il2CppDumper dengan `global-metadata.dat`. Mono: buka DLL.
   Unreal: SDK dumper. Flash/AIR: bongkar SWF/ABC.
3. **Pilih satu nilai kecil** dengan efek langsung. Jangan mulai dari mata uang.
4. **Cek apakah punya simbol:**
   ```bash
   readelf --dyn-syms -W lib/arm64-v8a/libil2cpp.so | grep -i nama
   ```
   Ada → pakai `"symbol"`. Tidak ada → butuh `"rva"`.
5. **Uji dulu secara pasif**: baca nilainya, bandingkan dengan yang tampil di
   layar. Kalau cocok, baru menulis.

Untuk IL2CPP, field statis biasanya berada di sekitar `il2cpp_` gambar kelas;
alamatnya `base + RVA`. `Player.$Wj` pada Soul Stealer misalnya `0x9A7FA80`.

---

## 8. Menguji

1. Pasang APK, buka panel, pastikan status **Connected**.
2. Nyalakan satu fitur. Baca status yang muncul:

| Status | Artinya | Tindakan |
|---|---|---|
| `OK` | patch terpasang | verifikasi di layar |
| `MISMATCH` | alamat benar, isi beda | cari ulang alamat / tambah offset |
| `WRITE_FAILED` | halaman dilindungi | sasaran mungkin kode, bukan data |
| `INVALID_RANGE` | alamat salah total | periksa base modul |
| `UNAVAILABLE` | engine belum dimuat | periksa `loadLibrary` |

3. Kalau crash, ambil logcat dan cari `DEBUG` / `libbriandyy`.
4. Matikan fitur, pastikan nilai kembali normal.

---

## 9. Kalau simbol tidak ada (RVA)

Tambahkan ke `native_profile.cpp`:

```cpp
extern "C" JNIEXPORT jlong JNICALL
Java_dev_overlaykit_engine_NativeEngine_resolveRvaNative(JNIEnv* env, jclass,
                                                         jstring module, jlong rva) {
    const std::string lib = toStd(env, module);
    if (lib.empty()) return 0;
    void* handle = openLoaded(lib);
    if (handle == nullptr) return 0;
    Dl_info info{};
    void* anchor = dlsym(handle, "JNI_OnLoad");
    if (anchor == nullptr || dladdr(anchor, &info) == 0) { dlclose(handle); return 0; }
    dlclose(handle);
    return static_cast<jlong>(reinterpret_cast<std::uintptr_t>(info.dli_fbase)) + rva;
}
```

Lalu di profil: `"rva": "0x9A7FA80"` dan di resolver Java pilih salah satu.

---

## 10. Hook: memaksa nilai balik

Patch menulis data. Kalau sasarannya **kode** (`WRITE_FAILED`, atau nilainya
dihitung ulang tiap frame), pakai hook. Hook melewati fungsi asli dan
mengembalikan nilai yang kamu tentukan.

```json
{ "id": "vip", "label": "VIP", "type": "hook", "mode": "return", "value": 1,
  "size": 1, "rva": "0x18D5480" }
```

| Kunci | Arti |
|---|---|
| `mode` | `return` (kembalikan `value`), `block` (kembalikan 0), `count` (hitung saja) |
| `size` | lebar nilai balik: `1` untuk bool, `4` untuk int, `8` untuk pointer/long |

Sasaran yang cocok: `IsVip`, `IsPremium`, `HasUnlocked`, `CanAfford`, getter
jumlah. Untuk fungsi `bool` pakai `size: 1`, untuk `int` pakai `size: 4`.

Fitur `hook` tampil sebagai toggle. Nyalakan = hook terpasang, matikan = dilepas.
Jumlah panggilan bisa dibaca lewat `nativeHookCount(id)`.

Yang belum didukung: meneruskan register ke fungsi asli (semua mode melewati
asli), dan nilai balik `float`/`double`.

---

## 11. Jebakan yang sudah memakan waktu

| Gejala | Penyebab nyata |
|---|---|
| Semua tulis gagal | `fopen("/proc/self/maps", "re")` — bionic menolak flag `e` |
| Gagal walau mode benar | `mprotect(PROT_EXEC)` ditolak W^X Android 10+; pakai `RW` dulu |
| `resolveSymbol` = 0 | library belum dimuat saat resolve |
| `libshadowhook.so` duplikat | prefab + `jniLibs`, perlu `pickFirsts` |
| Prefab gagal di x86 | ShadowHook tanpa binary x86 |
| YAML CI invalid | baris diawali kutip lalu diikuti token lain |
| Toast di thread non-Looper | panggil dari thread yang punya Looper |

---

## 12. Batasan yang jujur

- **ARM saja.** x86 tidak didukung.
- **Hanya proses sendiri.** Tanpa root, tidak bisa menyentuh game lain.
- **Butuh simbol atau RVA.** Game yang di-strip total butuh langkah 9.
- **Nilai server-authoritative tidak bisa dipalsukan.** Soul Stealer contohnya.
- **Hook hanya untuk nilai balik bilangan bulat.** `float`/`double` belum.
- **Satu fitur per profil.** Untuk banyak fitur, ubah ke array.

---

## 13. Checklist singkat

- [ ] APK disalin, bukan yang asli
- [ ] `.so` engine + shadowhook di `lib/<abi>/`
- [ ] dex panel ditambahkan sebagai `classesN.dex`
- [ ] manifest: izin overlay + deklarasi service
- [ ] service dijalankan setelah `loadLibrary`
- [ ] adapter ditulis, `expected` dibaca dinamis
- [ ] profil diisi, diuji baca dulu
- [ ] APK ditandatangani ulang
- [ ] status `OK` dan efek terlihat di layar
