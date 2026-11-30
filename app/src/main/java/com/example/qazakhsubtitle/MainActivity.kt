package com.example.qazakhsubtitle

import android.app.Activity
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private var selectedVideo: Uri? = null
    private var latestSrt: String? = null
    private lateinit var status: TextView
    private lateinit var apiKey: EditText
    private lateinit var pickButton: Button
    private lateinit var transcribeButton: Button
    private lateinit var saveButton: Button

    companion object {
        private const val PICK_VIDEO = 1001
        private const val SAVE_SRT = 1002
        private const val PREFS = "qazakh_subtitle_prefs"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 34, 28, 24)
            setBackgroundColor(0xFFF7F8FA.toInt())
        }

        val title = TextView(this).apply {
            text = "Qazakh Subtitle"
            textSize = 26f
            setTextColor(0xFF172033.toInt())
            gravity = Gravity.CENTER
        }
        layout.addView(title, matchWrap())

        val subtitle = TextView(this).apply {
            text = "Videodan qazax dilində SRT subtitr yarat"
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 22)
            setTextColor(0xFF4B5563.toInt())
        }
        layout.addView(subtitle, matchWrap())

        apiKey = EditText(this).apply {
            hint = "OpenAI API açarı (sk-...)"
            setSingleLine(true)
            inputType =  textPasswordType()
            setText(prefs.getString("api_key", "") ?: "")
        }
        layout.addView(apiKey, matchWrap())

        pickButton = Button(this).apply {
            text = "1. Videonu seç"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "video/*"
                }
                startActivityForResult(intent, PICK_VIDEO)
            }
        }
        layout.addView(pickButton, matchWrap())

        transcribeButton = Button(this).apply {
            text = "2. Qazaxca subtitr yarat"
            isEnabled = false
            setOnClickListener { startTranscription() }
        }
        layout.addView(transcribeButton, matchWrap())

        saveButton = Button(this).apply {
            text = "3. SRT faylını saxla"
            isEnabled = false
            setOnClickListener {
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/x-subrip"
                    putExtra(Intent.EXTRA_TITLE, "Kazakh_Subtitles.srt")
                }
                startActivityForResult(intent, SAVE_SRT)
            }
        }
        layout.addView(saveButton, matchWrap())

        status = TextView(this).apply {
            text = "Başlamaq üçün videonu seç."
            textSize = 14f
            setTextColor(0xFF374151.toInt())
            setPadding(4, 20, 4, 8)
        }
        layout.addView(status, matchWrap())

        val note = TextView(this).apply {
            text = "Qeyd: İnternet və OpenAI API açarı tələb olunur. Audio OpenAI Whisper xidmətinə göndərilir. API istifadəsi ödənişlidir. Bu ilkin versiya 25 MB-dan kiçik audio fayllar üçündür."
            textSize = 12f
            setTextColor(0xFF6B7280.toInt())
            setPadding(4, 18, 4, 4)
        }
        layout.addView(note, matchWrap())

        val scroll = ScrollView(this).apply { addView(layout) }
        setContentView(scroll)
    }

    private fun textPasswordType(): Int =
        android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = 10 }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        when (requestCode) {
            PICK_VIDEO -> {
                selectedVideo = data.data
                contentResolver.takePersistableUriPermission(
                    data.data!!, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                status.text = "Video seçildi. İndi subtitr yarada bilərsən."
                transcribeButton.isEnabled = true
            }
            SAVE_SRT -> {
                val uri = data.data!!
                try {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write((latestSrt ?: "").toByteArray(Charsets.UTF_8))
                    }
                    status.text = "SRT faylı saxlanıldı."
                } catch (e: Exception) {
                    status.text = "Saxlama xətası: ${e.message}"
                }
            }
        }
    }

    private fun startTranscription() {
        val key = apiKey.text.toString().trim()
        if (!key.startsWith("sk-")) {
            status.text = "Zəhmət olmasa OpenAI API açarını daxil et."
            return
        }
        val uri = selectedVideo ?: return
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("api_key", key).apply()
        transcribeButton.isEnabled = false
        pickButton.isEnabled = false
        status.text = "Videonun audiosu hazırlanır..."

        executor.execute {
            try {
                val audio = extractAudio(uri)
                if (audio.length() > 25L * 1024L * 1024L) {
                    throw Exception("Audio 25 MB limitini keçir. Bu versiya uzun videoları hissələrə bölmür.")
                }
                runOnUiThread { status.text = "Whisper qazax dilində danışığı tanıyır..." }
                val srt = callWhisper(audio, key)
                latestSrt = srt
                runOnUiThread {
                    status.text = "Hazırdır! Subtitr ${srt.lines().count { it.contains("-->") }} zamanlı hissədən ibarətdir."
                    saveButton.isEnabled = true
                    transcribeButton.isEnabled = true
                    pickButton.isEnabled = true
                }
                audio.delete()
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Xəta: ${e.message ?: "Naməlum xəta"}"
                    transcribeButton.isEnabled = true
                    pickButton.isEnabled = true
                }
            }
        }
    }

    private fun extractAudio(uri: Uri): File {
        val output = File(cacheDir, "audio_for_whisper.mp4")
        if (output.exists()) output.delete()

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(this, uri, null)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            if (audioTrack < 0 || format == null) throw Exception("Videoda audio treki tapılmadı.")
            extractor.selectTrack(audioTrack)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outTrack = muxer.addTrack(format)
            muxer.start()

            val bufferSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(256 * 1024)
            else 1024 * 1024
            val buffer = java.nio.ByteBuffer.allocateDirect(bufferSize)
            val info = android.media.MediaCodec.BufferInfo()

            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(outTrack, buffer, info)
                extractor.advance()
            }
            muxer.stop()
            return output
        } finally {
            try { muxer?.release() } catch (_: Exception) {}
            extractor.release()
        }
    }

    private fun callWhisper(audio: File, key: String): String {
        val boundary = "----QazakhSubtitle${System.currentTimeMillis()}"
        val connection = (URL("https://api.openai.com/v1/audio/transcriptions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 30000
            readTimeout = 180000
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }

        connection.outputStream.use { out ->
            fun field(name: String, value: String) {
                out.write("--$boundary\r\n".toByteArray())
                out.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray())
                out.write(value.toByteArray(Charsets.UTF_8))
                out.write("\r\n".toByteArray())
            }
            field("model", "whisper-1")
            field("language", "kk")
            field("response_format", "srt")

            out.write("--$boundary\r\n".toByteArray())
            out.write("Content-Disposition: form-data; name=\"file\"; filename=\"audio.mp4\"\r\n".toByteArray())
            out.write("Content-Type: audio/mp4\r\n\r\n".toByteArray())
            FileInputStream(audio).use { input -> input.copyTo(out) }
            out.write("\r\n--$boundary--\r\n".toByteArray())
        }

        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        connection.disconnect()
        if (code !in 200..299) throw Exception("OpenAI API ($code): $response")
        return response
    }
}
