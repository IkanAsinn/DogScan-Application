# Uji teknis DogScan

Tujuan: memastikan bagian tersulit aplikasi bisa dibuat, sebelum menulis aplikasi Android-nya.
Dijalankan 30 Desember 2026 di komputer Linux 4 inti, **bukan di ponsel**.

| Bagian | Hasil |
|---|---|
| Scan: potong, putar, ratakan, hapus bayangan, ekspor | Lolos |
| Dua jepretan (tanpa kilat + dengan kilat) | Lolos pada foto simulasi, belum diuji dengan foto asli |
| PDF | Tidak diuji di sini (memakai komponen Android) |
| Word (DOCX) | Mirip, tetapi **tidak persis sama** dengan Microsoft Word |
| Excel, PowerPoint | Terbuka dan tampak wajar, belum ada pembanding dari Microsoft Office |

## Mesin scan (`scan/`)

Urutan: `PageFinder` → `straighten` → `Upright` → `Flattener` → `level_lines` → `even_light` → `look` → ekspor.
Hanya memakai fungsi OpenCV yang juga ada di Android, ditambah tiga model kecil (total 43 MB sebelum dikecilkan).

Ketepatan baca teks (OCR), 29 foto ponsel dari 13 dokumen SmartDoc2015-OCR. Bayangan dan silau adalah **simulasi**
di atas foto asli:

| Kondisi | Rata-rata | Terburuk | Tidak rata |
|---|---|---|---|
| Foto asli, hanya dipotong | 99,9% | 99,5% | 5,7 |
| Foto asli, mesin DogScan (Clean) | 99,9% | 99,4% | 1,2 |
| Berbayangan, hanya dipotong | 32,1% | 3,7% | 54,3 |
| Berbayangan, mesin DogScan (Clean) | 99,9% | 99,6% | 2,4 |
| Berbayangan, mesin DogScan (B&W) | 99,9% | 99,2% | 2,4 |
| Berbayangan, model AI DocShadow | 99,9% | 99,6% | 5,8 |
| Silau lampu kilat, hanya dipotong | 95,0% | 84,7% | 20,0 |
| Dua jepretan digabung | 99,9% | 99,6% | 0,0 |

"Tidak rata" = simpangan terang kertas di seluruh halaman, 0 = rata sempurna.

Waktu: sekitar 1,1 detik per foto 8–13 MP di komputer ini. Hampir separuhnya langkah penjaga warna cap, yang belum dioptimalkan.

Foto ponsel nyata dari pengguna (10 foto, tidak disimpan di repositori):

- Halaman ditemukan dengan tepat di 8 dari 10 foto. Pada 2 foto lain kertasnya terpotong keluar bingkai, jadi
  potongannya terlalu lebar; teksnya tetap terbaca. Deteksi tepi klasik tanpa model hanya benar di 4 dari 10.
- Arah halaman benar pada semua 156 percobaan (39 foto × 4 arah).

Keputusan:

- **DocShadow AI (120 MB) tidak dipakai.** Ketepatan bacanya sama, tetapi 1,4 detik per halaman, masih menyisakan
  bayangan pada foto nyata, dan menambah 115 MB.
- Cap dan tanda tangan berwarna pucat sempat hilang di filter Clean dan B&W; sekarang dipertahankan (`_keep_colour`).

Yang masih kurang:

- Kertas yang sangat bergelombang masih menyisakan kemiringan sekitar 1° di beberapa baris.
- Jari yang memegang kertas tetap terlihat di hasil.
- Tinta yang memang sudah pudar tidak bisa dimunculkan kembali.

## Dokumen Office (`office/`)

Pembanding: 11 DOCX yang PDF-nya dibuat Microsoft Word (7 dokumen PBB, 4 spesifikasi Microsoft).
Angka = bagian baris yang putus di kata yang persis sama dengan Word.

| | PBB (Times New Roman) | Microsoft (Verdana) |
|---|---|---|
| LibreOffice 24.2, hanya DejaVu, tanpa paket font | 5% | 77% |
| LibreOffice 24.2 + paket font (`fonts.conf`) | **85%** | **78%** |
| LibreOffice 26.8 + paket font | 80% | 77% |

- Paket font wajib disertakan; tanpa itu dokumen berantakan.
- Pergeseran kecil menumpuk: dokumen pendek jumlah halamannya umumnya sama atau selisih 1, dokumen panjang selisih 1–4 halaman (24.2).
- Versi LibreOffice lebih baru tidak otomatis lebih mirip.
- ONLYOFFICE dicoba sekilas: juga tidak persis sama, dan lisensinya AGPL atau berbayar.

Jadi janji "persis seperti di PC" hanya bisa dipenuhi untuk PDF. Untuk Office perlu keputusan tersendiri.

## Menjalankan

```sh
pip install -r requirements.txt          # juga butuh: tesseract, libreoffice
cd scan
sh get_models.sh models && python export_uvdoc_grid.py models/UVDoc.onnx models/uvdoc_grid.onnx
python scan.py models hasil foto1.jpg foto2.jpg --look clean     # clean, color, gray, bw
python get_test_photos.py foto_uji && mkdir -p hasil && python benchmark.py models foto_uji hasil
```

## Lisensi komponen

DocAligner Apache-2.0 · PP-LCNet_x1_0_doc_ori Apache-2.0 · UVDoc MIT · OpenCV Apache-2.0 · LibreOffice MPL-2.0 ·
SmartDoc2015-OCR CC BY 4.0 (hanya untuk uji)
