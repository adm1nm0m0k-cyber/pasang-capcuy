package id.capcut.pasang;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Pasang CapCut: timpa proyek kosong di CapCut ori dengan hasil convert (zip).
 * Butuh root. Logikanya sama dengan pasang_capcut.sh.
 */
public class MainActivity extends Activity {

    static final String PKG = "com.lemon.lvoverseas";
    static final String DD = "/data/data/" + PKG + "/files/newdrafts";
    static final String STORE = "/storage/emulated/0";
    static final Pattern ID_RE = Pattern.compile("^[A-Z0-9]{8}-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{12}$");

    final Handler ui = new Handler(Looper.getMainLooper());
    RadioGroup zipGroup, projGroup;
    TextView logView;
    Button btnTimpa, btnMuat;
    volatile boolean sibuk = false;

    // ---------------------------------------------------------------- UI

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = dp(14);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView judul = new TextView(this);
        judul.setText("Pasang CapCut");
        judul.setTextSize(22);
        judul.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(judul);

        root.addView(label("1. Pilih zip hasil convert"));
        zipGroup = new RadioGroup(this);
        root.addView(zipGroup);

        root.addView(label("2. Pilih proyek yang mau ditimpa"));
        projGroup = new RadioGroup(this);
        root.addView(projGroup);

        LinearLayout tombol = new LinearLayout(this);
        tombol.setOrientation(LinearLayout.HORIZONTAL);
        tombol.setPadding(0, dp(12), 0, dp(12));
        btnMuat = new Button(this);
        btnMuat.setText("Muat ulang");
        btnMuat.setOnClickListener(v -> muat());
        btnTimpa = new Button(this);
        btnTimpa.setText("TIMPA");
        btnTimpa.setTypeface(Typeface.DEFAULT_BOLD);
        btnTimpa.setOnClickListener(v -> konfirmasi());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tombol.addView(btnMuat, lp);
        tombol.addView(btnTimpa, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(tombol);

        root.addView(label("Log"));
        logView = new TextView(this);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextSize(12);
        logView.setTextIsSelectable(true);
        root.addView(logView);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        muat();
    }

    TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(14), 0, dp(4));
        return t;
    }

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    void log(final String s) {
        ui.post(() -> logView.append(s + "\n"));
    }

    void setSibuk(final boolean b) {
        sibuk = b;
        ui.post(() -> {
            btnTimpa.setEnabled(!b);
            btnMuat.setEnabled(!b);
        });
    }

    // ---------------------------------------------------------------- root

    static class Hasil {
        int kode;
        String out;
    }

    /** Jalankan perintah shell sebagai root. Perintah dikirim lewat stdin supaya aman dari masalah tanda kutip. */
    static Hasil su(String cmd) {
        Hasil h = new Hasil();
        try {
            ProcessBuilder pb = new ProcessBuilder("su");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            OutputStream os = p.getOutputStream();
            os.write((cmd + "\nexit\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.close();
            h.out = bacaSemua(p.getInputStream());
            h.kode = p.waitFor();
        } catch (Exception e) {
            h.kode = -1;
            h.out = "ERROR: " + e.getMessage();
        }
        return h;
    }

    static String q(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    static String bacaSemua(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new String(bo.toByteArray(), StandardCharsets.UTF_8);
    }

    // ---------------------------------------------------------------- muat daftar

    void muat() {
        if (sibuk) return;
        setSibuk(true);
        new Thread(() -> {
            try {
                Hasil cek = su("id -u");
                String[] baris = cek.out.trim().split("\n");
                if (cek.kode != 0 || !baris[baris.length - 1].trim().equals("0")) {
                    log("Root belum diizinkan buat aplikasi ini.\nIzinkan root di pengaturan Redfinger, lalu ketuk Muat ulang.\n" + cek.out.trim());
                    return;
                }

                Hasil z = su("ls -t " + STORE + "/*.zip " + STORE + "/Download/*.zip 2>/dev/null");
                final List<String> zips = new ArrayList<>();
                for (String l : z.out.split("\n")) {
                    l = l.trim();
                    if (l.endsWith(".zip")) zips.add(l);
                }

                Hasil pr = su("cd " + DD + " || exit 1\n"
                        + "for p in $(ls -t | head -40); do\n"
                        + "  case \"$p\" in ????????-????-????-????-????????????) ;; *) continue ;; esac\n"
                        + "  n=$(grep -o '\"name\":\"[^\"]*\",\"new_version\"' \"$p/$p.json\" 2>/dev/null | head -1 | sed 's/\"name\":\"//; s/\",\"new_version\"//')\n"
                        + "  echo \"$p|$n\"\n"
                        + "done | head -8");
                final List<String[]> projs = new ArrayList<>();
                for (String l : pr.out.split("\n")) {
                    int i = l.indexOf('|');
                    if (i < 0) continue;
                    String id = l.substring(0, i).trim();
                    if (ID_RE.matcher(id).matches()) projs.add(new String[]{id, l.substring(i + 1).trim()});
                }

                ui.post(() -> {
                    zipGroup.removeAllViews();
                    for (String path : zips) {
                        RadioButton rb = new RadioButton(this);
                        String folder = path.startsWith(STORE + "/Download/") ? "  (Download)" : "";
                        rb.setText(new File(path).getName() + folder);
                        rb.setTag(path);
                        rb.setId(View.generateViewId());
                        zipGroup.addView(rb);
                    }
                    if (zipGroup.getChildCount() > 0) ((RadioButton) zipGroup.getChildAt(0)).setChecked(true);

                    projGroup.removeAllViews();
                    for (String[] p : projs) {
                        RadioButton rb = new RadioButton(this);
                        String nama = p[1].isEmpty() ? "(tanpa nama)" : p[1];
                        rb.setText(nama + "\n" + p[0]);
                        rb.setTag(p[0]);
                        rb.setId(View.generateViewId());
                        projGroup.addView(rb);
                    }
                    if (projGroup.getChildCount() > 0) ((RadioButton) projGroup.getChildAt(0)).setChecked(true);
                });
                log("Ketemu " + zips.size() + " zip dan " + projs.size() + " proyek.");
                if (zips.isEmpty()) log("Upload zip ke penyimpanan internal atau Download dulu.");
                if (projs.isEmpty()) log("Bikin proyek baru di CapCut dulu.");
            } finally {
                setSibuk(false);
            }
        }).start();
    }

    String terpilih(RadioGroup g) {
        int id = g.getCheckedRadioButtonId();
        if (id == -1) return null;
        View v = g.findViewById(id);
        return v == null ? null : (String) v.getTag();
    }

    void konfirmasi() {
        if (sibuk) return;
        final String zip = terpilih(zipGroup);
        final String proj = terpilih(projGroup);
        if (zip == null || proj == null) {
            log("Pilih zip dan proyek dulu.");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Timpa proyek?")
                .setMessage("Zip:\n" + new File(zip).getName() + "\n\nProyek:\n" + proj
                        + "\n\nIsi proyek ini bakal diganti. Isi lamanya di-backup ke folder backup_proyek.")
                .setPositiveButton("Timpa", (d, w) -> timpa(zip, proj))
                .setNegativeButton("Batal", null)
                .show();
    }

    // ---------------------------------------------------------------- proses timpa

    void timpa(final String zip, final String id) {
        setSibuk(true);
        ui.post(() -> logView.setText(""));
        new Thread(() -> {
            File kerja = new File(getCacheDir(), "kerja");
            boolean berhasil = false;
            try {
                hapus(kerja);
                if (!kerja.mkdirs()) throw new IOException("nggak bisa bikin folder kerja");
                File zipLokal = new File(kerja, "in.zip");
                int uidApp = android.os.Process.myUid();

                log("Menutup CapCut & menyalin zip...");
                Hasil h = su("am force-stop " + PKG + "\n"
                        + "cp " + q(zip) + " " + q(zipLokal.getAbsolutePath()) + " || exit 1\n"
                        + "chown " + uidApp + ":" + uidApp + " " + q(zipLokal.getAbsolutePath()) + "\n"
                        + "chmod 644 " + q(zipLokal.getAbsolutePath()) + "\n"
                        + "chcon \"$(stat -c %C " + q(kerja.getAbsolutePath()) + ")\" " + q(zipLokal.getAbsolutePath()) + " 2>/dev/null\n"
                        + "echo OK");
                if (!h.out.contains("OK") || !zipLokal.canRead()) throw new IOException("gagal nyalin zip: " + h.out.trim());

                log("Mengekstrak zip...");
                File src = new File(kerja, "src");
                ekstrak(zipLokal, src);
                zipLokal.delete();

                File draf = cariDraf(src, 4);
                if (draf == null) throw new IOException("isi zip bukan proyek CapCut (file draf nggak ketemu)");
                String oldId = draf.getName();
                log("Draf asal: " + oldId);

                String base = "/data/user/0/" + PKG + "/files/newdrafts/" + id;
                String teks = new String(bacaFile(new File(draf, oldId + ".json")), StandardCharsets.UTF_8);
                int nPh = hitung(teks, "##placeholder##");
                teks = teks.replace("##placeholder##", base).replace(oldId, id);
                teks = teks.replaceAll("\"update_time\":[0-9]+", "\"update_time\":" + System.currentTimeMillis());
                String nama = cariNama(teks);
                log("Proyek: " + nama);
                log("Placeholder diganti: " + nPh);

                File out = new File(kerja, "out");
                out.mkdirs();
                tulis(new File(out, id + ".json"), teks);
                tulis(new File(out, id + ".json.guard_backup"), teks);
                tulis(new File(out, "draft_extra_data.json"),
                        "{\"data\":{\"material_lab\":{\"map\":{},\"projectId\":\"" + id + "\"}},\"version\":\"0.0.1\"}");
                tulis(new File(out, "extra_info.json"),
                        "{\"is_normal_save\":true,\"av_file_info\":{},\"retouch_cover\":{}}");

                log("Menimpa proyek " + id + "...");
                String T = DD + "/" + id;
                String S = draf.getAbsolutePath();
                h = su("T=" + q(T) + "\n"
                        + "S=" + q(S) + "\n"
                        + "[ -d \"$T\" ] || { echo 'proyek nggak ketemu'; exit 1; }\n"
                        + "mkdir -p " + STORE + "/backup_proyek\n"
                        + "rm -rf " + STORE + "/backup_proyek/" + id + "\n"
                        + "cp -r \"$T\" " + STORE + "/backup_proyek/" + id + "\n"
                        + "rm -rf \"$T/material\"\n"
                        + "for x in material common_attachment cover.png; do [ -e \"$S/$x\" ] && cp -r \"$S/$x\" \"$T/\"; done\n"
                        + "cp " + q(out.getAbsolutePath()) + "/* \"$T/\" || exit 1\n"
                        + "U=$(stat -c %u " + DD + ")\n"
                        + "chown -R \"$U:$U\" \"$T\"\n"
                        + "CTX=$(stat -c %C " + DD + " 2>/dev/null)\n"
                        + "[ -n \"$CTX\" ] && chcon -R \"$CTX\" \"$T\" 2>/dev/null\n"
                        + "rm -rf " + q(kerja.getAbsolutePath()) + "\n"
                        + "echo SELESAI");
                if (!h.out.contains("SELESAI")) throw new IOException("gagal nimpa: " + h.out.trim());

                log("");
                log("BERES: \"" + nama + "\" udah dipasang ke " + id);
                log("Backup proyek kosong: backup_proyek/" + id);
                su("monkey -p " + PKG + " -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1");
                berhasil = true;
            } catch (Exception e) {
                log("GAGAL: " + e.getMessage());
                su("rm -rf " + q(kerja.getAbsolutePath()));
            } finally {
                setSibuk(false);
                if (berhasil) ui.post(this::muat);
            }
        }).start();
    }

    // ---------------------------------------------------------------- helper file

    static void ekstrak(File zip, File tujuan) throws IOException {
        tujuan.mkdirs();
        String akar = tujuan.getCanonicalPath() + File.separator;
        byte[] buf = new byte[65536];
        try (ZipInputStream zin = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                File f = new File(tujuan, e.getName());
                if (!f.getCanonicalPath().startsWith(akar)) continue; // jaga-jaga path aneh
                if (e.isDirectory()) {
                    f.mkdirs();
                } else {
                    f.getParentFile().mkdirs();
                    try (FileOutputStream fo = new FileOutputStream(f)) {
                        int n;
                        while ((n = zin.read(buf)) > 0) fo.write(buf, 0, n);
                    }
                }
            }
        }
    }

    /** Cari folder yang berisi <nama_folder>.json */
    static File cariDraf(File dir, int kedalaman) {
        if (dir == null || !dir.isDirectory()) return null;
        if (new File(dir, dir.getName() + ".json").isFile()) return dir;
        if (kedalaman <= 0) return null;
        File[] isi = dir.listFiles();
        if (isi == null) return null;
        for (File f : isi) {
            File r = cariDraf(f, kedalaman - 1);
            if (r != null) return r;
        }
        return null;
    }

    static byte[] bacaFile(File f) throws IOException {
        return bacaSemua(new FileInputStream(f)).getBytes(StandardCharsets.UTF_8);
    }

    static void tulis(File f, String s) throws IOException {
        try (FileOutputStream fo = new FileOutputStream(f)) {
            fo.write(s.getBytes(StandardCharsets.UTF_8));
        }
    }

    static int hitung(String s, String cari) {
        int n = 0, i = 0;
        while ((i = s.indexOf(cari, i)) >= 0) {
            n++;
            i += cari.length();
        }
        return n;
    }

    static String cariNama(String teks) {
        java.util.regex.Matcher m = Pattern.compile("\"name\":\"([^\"]*)\",\"new_version\"").matcher(teks);
        return m.find() ? m.group(1) : "(tanpa nama)";
    }

    static void hapus(File f) {
        if (f == null || !f.exists()) return;
        File[] isi = f.listFiles();
        if (isi != null) for (File c : isi) hapus(c);
        f.delete();
    }
}
