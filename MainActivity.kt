package com.tiktokdl.app

import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var etLink: EditText
    private lateinit var btnPaste: Button
    private lateinit var btnVideo: Button
    private lateinit var btnAudio: Button
    private lateinit var progress: ProgressBar
    private lateinit var tvStatus: TextView

    @Volatile
    private var ready = false

    @Volatile
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etLink = findViewById(R.id.etLink)
        btnPaste = findViewById(R.id.btnPaste)
        btnVideo = findViewById(R.id.btnVideo)
        btnAudio = findViewById(R.id.btnAudio)
        progress = findViewById(R.id.progress)
        tvStatus = findViewById(R.id.tvStatus)

        btnPaste.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            etLink.setText(extractUrl(text) ?: text)
        }
        btnVideo.setOnClickListener { download(audio = false) }
        btnAudio.setOnClickListener { download(audio = true) }

        handleIntent(intent)
        refreshButtons()
        tvStatus.text = "Preparando motor de descarga…"

        Thread {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
                ui { tvStatus.text = "Actualizando yt-dlp…" }
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(applicationContext)
                } catch (_: Exception) {
                    // Sin internet o sin actualización: se usa la versión incluida
                }
                ready = true
                ui {
                    tvStatus.text = "Listo. Pega un enlace de TikTok."
                    refreshButtons()
                }
            } catch (e: Exception) {
                ui { tvStatus.text = "Error al iniciar: ${e.message}" }
            }
        }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            etLink.setText(extractUrl(text) ?: text)
        }
    }

    private fun extractUrl(text: String): String? =
        Regex("https?://\\S+").find(text)?.value

    private fun ui(block: () -> Unit) = runOnUiThread(block)

    private fun refreshButtons() {
        val enabled = ready && !busy
        btnVideo.isEnabled = enabled
        btnAudio.isEnabled = enabled
    }

    private fun download(audio: Boolean) {
        val url = extractUrl(etLink.text.toString())
        if (url == null) {
            Toast.makeText(this, "Pega un enlace válido", Toast.LENGTH_SHORT).show()
            return
        }
        busy = true
        refreshButtons()
        progress.progress = 0
        tvStatus.text = if (audio) "Descargando audio…" else "Descargando video…"

        Thread {
            val dir = File(cacheDir, "dl/${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val req = YoutubeDLRequest(url)
                req.addOption("--no-playlist")
                req.addOption("-o", dir.absolutePath + "/%(id)s.%(ext)s")
                if (audio) {
                    req.addOption("-x")
                    req.addOption("--audio-format", "mp3")
                    req.addOption("--audio-quality", "0")
                } else {
                    req.addOption("-f", "best[ext=mp4]/best")
                }

                YoutubeDL.getInstance().execute(req, callback = { p, _, _ ->
                    ui { progress.progress = p.toInt().coerceIn(0, 100) }
                })

                val file = dir.listFiles()
                    ?.filter { !it.name.endsWith(".part") }
                    ?.maxByOrNull { it.length() }
                    ?: throw Exception("No se generó ningún archivo")

                saveToDownloads(file)
                ui {
                    progress.progress = 100
                    tvStatus.text = "✅ Guardado en Descargas/TikTokDL"
                }
            } catch (e: Exception) {
                ui { tvStatus.text = "❌ Error: ${e.message?.take(300)}" }
            } finally {
                dir.deleteRecursively()
                busy = false
                ui { refreshButtons() }
            }
        }.start()
    }

    private fun saveToDownloads(file: File) {
        val mime = when (file.extension.lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            else -> "application/octet-stream"
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "tiktok_${file.name}")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/TikTokDL"
            )
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw Exception("No se pudo crear el archivo en Descargas")
        contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { it.copyTo(out) }
        } ?: throw Exception("No se pudo escribir el archivo")
    }
}
