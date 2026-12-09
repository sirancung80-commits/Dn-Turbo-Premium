package com.neo.aovmod

import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import rikka.shizuku.Shizuku
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private val SHIZUKU_CODE = 1001

    // Target path khusus Liên Quân Mobile v1.64.1.11 (Server VN)
    private val TARGET_GAME_PKG = "com.garena.game.kgvn"
    private val GAME_RES_PATH = "/storage/emulated/0/Android/data/$TARGET_GAME_PKG/files/Resources/1.64.1"
    private val BACKUP_PATH = "/storage/emulated/0/Android/data/$TARGET_GAME_PKG/files/Resources_Backup"

    private val requestPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_CODE) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                updateStatus("Shizuku: Terhubung & Diizinkan (v1.64.1.11 Ready)")
            } else {
                updateStatus("Shizuku: Izin Ditolak!")
            }
        }
    }

    // Picker untuk file .zip Mod Skin / Map / Cam
    private val pickZipLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { processZipMod(it) }
    }

    // Picker untuk file .mp4 Mod Video Lobby
    private val pickVideoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { processVideoMod(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        val btnCheckShizuku: Button = findViewById(R.id.btnCheckShizuku)
        val btnModZip: Button = findViewById(R.id.btnModZip)
        val btnModVideo: Button = findViewById(R.id.btnModVideo)
        val btnResetMod: Button = findViewById(R.id.btnResetMod)

        Shizuku.addRequestPermissionResultListener(requestPermissionListener)
        checkShizukuStatus()

        btnCheckShizuku.setOnClickListener { checkShizukuStatus() }
        btnModZip.setOnClickListener {
            if (isShizukuReady()) pickZipLauncher.launch("application/zip")
        }
        btnModVideo.setOnClickListener {
            if (isShizukuReady()) pickVideoLauncher.launch("video/mp4")
        }
        btnResetMod.setOnClickListener {
            if (isShizukuReady()) resetModFiles()
        }
    }

    private fun checkShizukuStatus() {
        if (!Shizuku.pingBinder()) {
            updateStatus("Shizuku: Tidak Aktif (Jalankan layanan Shizuku dulu)")
            return
        }
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            updateStatus("Shizuku: Aktif & Siap | Target: $TARGET_GAME_PKG (1.64.1.11)")
        } else {
            Shizuku.requestPermission(SHIZUKU_CODE)
        }
    }

    private fun isShizukuReady(): Boolean {
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Aktifkan & izinkan Shizuku terlebih dahulu!", Toast.LENGTH_SHORT).show()
            checkShizukuStatus()
            return false
        }
        return true
    }

    private fun processZipMod(uri: Uri) {
        updateStatus("Mengekstrak file ZIP...")
        Thread {
            try {
                val tempExtractDir = File(cacheDir, "mod_extract")
                if (tempExtractDir.exists()) tempExtractDir.deleteRecursively()
                tempExtractDir.mkdirs()

                contentResolver.openInputStream(uri)?.use { inputStream ->
                    ZipInputStream(inputStream).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val outFile = File(tempExtractDir, entry.name)
                            // Mencegah Zip Path Traversal
                            if (!outFile.canonicalPath.startsWith(tempExtractDir.canonicalPath)) {
                                throw SecurityException("Invalid ZIP entry")
                            }
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                }

                // Pastikan folder Resources ada, lalu salin isi ekstrak via Shell Shizuku
                val cmd = "mkdir -p \"$GAME_RES_PATH\" && cp -rf \"${tempExtractDir.absolutePath}/\"* \"$GAME_RES_PATH/\""
                val exitCode = runShizukuShell(cmd)

                runOnUiThread {
                    if (exitCode == 0) {
                        updateStatus("Sukses! Mod ZIP berhasil dipasang ke v1.64.1.11")
                    } else {
                        updateStatus("Gagal menyalin file (Exit Code: $exitCode). Pastikan data game sudah terunduh.")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { updateStatus("Error: ${e.message}") }
            }
        }.start()
    }

    private fun processVideoMod(uri: Uri) {
        updateStatus("Memproses Mod Video Lobby...")
        Thread {
            try {
                val tempVideo = File(cacheDir, "LoginVideo.mp4")
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempVideo).use { output -> input.copyTo(output) }
                }

                // Path umum video login/lobby pada client 1.64.1
                val videoTargetDir = "$GAME_RES_PATH/assetbundle/video"
                val cmd = "mkdir -p \"$videoTargetDir\" && cp -f \"${tempVideo.absolutePath}\" \"$videoTargetDir/LoginVideo.mp4\""
                val exitCode = runShizukuShell(cmd)

                runOnUiThread {
                    if (exitCode == 0) {
                        updateStatus("Sukses! Video Lobby berhasil diganti.")
                    } else {
                        updateStatus("Gagal memasang video (Code: $exitCode)")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { updateStatus("Error Video: ${e.message}") }
            }
        }.start()
    }

    private fun resetModFiles() {
        updateStatus("Membersihkan file mod...")
        Thread {
            // Menghapus folder modifikasi (Ages, Prefab_Characters, Databin) agar game kembali ke aset bawaan
            val cmd = "rm -rf \"$GAME_RES_PATH/Ages\" \"$GAME_RES_PATH/Prefab_Characters\" \"$GAME_RES_PATH/Databin\""
            val exitCode = runShizukuShell(cmd)
            runOnUiThread {
                if (exitCode == 0) {
                    updateStatus("Reset Selesai! File mod telah dihapus.")
                } else {
                    updateStatus("Gagal mereset file (Code: $exitCode)")
                }
            }
        }.start()
    }

    private fun runShizukuShell(command: String): Int {
        return try {
            val process = Shizuku.newProcess(arrayOf("sh", "-c", command), null, null)
            process.waitFor()
        } catch (e: Exception) {
            -1
        }
    }

    private fun updateStatus(msg: String) {
        tvStatus.text = msg
    }

    override fun onDestroy() {
        super.onDestroy()
        Shizuku.removeRequestPermissionResultListener(requestPermissionListener)
    }
}
