
package com.example.qazakhsubtitle

import android.app.Activity
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import dev.ffmpegkit.whisper.Whisper
import dev.ffmpegkit.whisper.WhisperConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : Activity() {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var selectedVideo: Uri? = null
    private var latestSrt: String? = null

    private lateinit var status: TextView
    private lateinit var pickButton: Button
    private lateinit var transcribeButton: Button
    private lateinit var saveButton: Button

    companion object {
        private const val PICK_VIDEO = 1001
        private const val SAVE_SRT = 1002

        private const val MODEL_URL =
            "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.bin"

        private const val MODEL_NAME = "ggml-base.bin"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
            text = "Videodan qazax dilində offline SRT subtitr yarat"
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 22)
            setTextColor(0xFF4B5563.toInt())
        }
        layout.addView(subtitle, matchWrap())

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
            setOnClickListener {
                startTranscription()
            }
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
            text = "Qeyd: Whisper modeli ilk dəfə internet vasitəsilə yüklənir. Sonrakı transkripsiyalar telefonda, offline həyata keçirilir. API açarı və transkripsiya ödənişi tələb olunmur."
            textSize = 12f
            setTextColor(0xFF6B7280.toInt())
            setPadding(4, 18, 4, 4)
        }
        layout.addView(note, matchWrap())

        setContentView(ScrollView(this).apply {
            addView(layout)
        })
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply {
        bottomMargin = 10
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (resultCode != RESULT_OK || data?.data == null) return

        when (requestCode) {
            PICK_VIDEO -> {
                selectedVideo = data.data

                try {
                    contentResolver.takePersistableUriPermission(
                        data.data!!,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }

                status.text = "Video seçildi. İndi subtitr yarada bilərsən."
                transcribeButton.isEnabled = true
            }

            SAVE_SRT -> {
                try {
                    contentResolver.openOutputStream(data.data!!)?.use { out ->
                        out.write(
                            (latestSrt ?: "").toByteArray(Charsets.UTF_8)
                        )
                    }
                    status.text = "SRT faylı uğurla saxlanıldı."
                } catch (e: Exception) {
                    status.text = "Saxlama xətası: ${e.message}"
                }
            }
        }
    }

    private fun startTranscription() {
        val uri = selectedVideo ?: return

        transcribeButton.isEnabled = false
        pickButton.isEnabled = false
        saveButton.isEnabled = false

        scope.launch {
            var model: dev.ffmpegkit.whisper.WhisperModel? = null
            var audioMp4: File? = null
            var audioWav: File? = null

            try {
                val result = withContext(Dispatchers.IO) {

                    val modelFile = File(filesDir, MODEL_NAME)

                    if (!modelFile.exists() || modelFile.length() < 100_000_000L) {
                        modelFile.delete()

                        withContext(Dispatchers.Main) {
                            status.text = "Whisper modeli yüklənir. Bu, ilk dəfə baş verir..."
                        }

                        downloadModel(modelFile) { percent ->
                            runOnUiThread {
                                status.text = "Whisper modeli yüklənir: $percent%"
                            }
                        }
                    }

                    withContext(Dispatchers.Main) {
                        status.text = "Whisper modeli hazırlanır..."
                    }

                    model = Whisper.loadModel(
                        this@MainActivity,
                        modelFile.absolutePath
                    )

                    withContext(Dispatchers.Main) {
                        status.text = "Videonun audiosu çıxarılır..."
                    }

                    audioMp4 = extractAudio(uri)

                    audioWav = File(cacheDir, "whisper_audio.wav")
                    if (audioWav!!.exists()) audioWav!!.delete()

                    withContext(Dispatchers.Main) {
                        status.text = "Audio WAV formatına çevrilir..."
                    }

                    val command =
                        "-y -i ${quote(audioMp4!!.absolutePath)} " +
                        "-vn -ac 1 -ar 16000 -c:a pcm_s16le " +
                        quote(audioWav!!.absolutePath)

                    val session = FFmpegKit.execute(command)

                    if (!ReturnCode.isSuccess(session.getReturnCode())) {
                        throw Exception(
                            "Audio çevrilmədi: ${session.getOutput()}"
                        )
                    }

                    if (!audioWav!!.exists() || audioWav!!.length() == 0L) {
                        throw Exception("WAV audio faylı yaradıla bilmədi.")
                    }

                    withContext(Dispatchers.Main) {
                        status.text = "Whisper qazax dilində danışığı tanıyır..."
                    }

                    val transcription = Whisper.transcribe(
                        model!!,
                        audioWav!!.absolutePath,
                        WhisperConfig(language = "kk")
                    )

                    createSrt(transcription.segments)
                }

                latestSrt = result

                status.text =
                    "Hazırdır! ${result.lines().count { it.contains("-->") }} subtitr hissəsi yaradıldı."

                saveButton.isEnabled = true

            } catch (e: Exception) {
                status.text = "Xəta: ${e.message ?: "Naməlum xəta"}"

            } finally {
                withContext(Dispatchers.IO) {
                    try {
                        model?.let { Whisper.releaseModel(it) }
                    } catch (_: Exception) {
                    }

                    audioMp4?.delete()
                    audioWav?.delete()
                }

                transcribeButton.isEnabled = true
                pickButton.isEnabled = true
            }
        }
    }

    private fun downloadModel(
        destination: File,
        onProgress: (Int) -> Unit
    ) {
        val connection = URL(MODEL_URL).openConnection() as HttpURLConnection

        try {
            connection.connectTimeout = 30000
            connection.readTimeout = 120000
            connection.instanceFollowRedirects = true

            connection.connect()

            if (connection.responseCode !in 200..299) {
                throw Exception("Model yüklənmədi: HTTP ${connection.responseCode}")
            }

            val total = connection.contentLengthLong
            val temporary = File(filesDir, "$MODEL_NAME.part")

            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    var count: Int
                    var lastPercent = -1

                    while (input.read(buffer).also { count = it } != -1) {
                        output.write(buffer, 0, count)
                        downloaded += count

                        if (total > 0) {
                            val percent =
                                ((downloaded * 100) / total).toInt()

                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }

            if (temporary.length() < 100_000_000L) {
                temporary.delete()
                throw Exception("Model faylı natamam yükləndi.")
            }

            if (destination.exists()) destination.delete()

            if (!temporary.renameTo(destination)) {
                temporary.copyTo(destination, overwrite = true)
                temporary.delete()
            }

        } finally {
            connection.disconnect()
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

            if (audioTrack < 0 || format == null) {
                throw Exception("Videoda audio treki tapılmadı.")
            }

            extractor.selectTrack(audioTrack)

            muxer = MediaMuxer(
                output.absolutePath,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            )

            val outTrack = muxer.addTrack(format)
            muxer.start()

            val bufferSize =
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                        .coerceAtLeast(256 * 1024)
                } else {
                    1024 * 1024
                }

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

            if (output.length() == 0L) {
                throw Exception("Videodan audio çıxarıla bilmədi.")
            }

            return output

        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {
            }

            extractor.release()
        }
    }

    private fun createSrt(segments: List<*>): String {
        val output = StringBuilder()

        segments.forEachIndexed { index, segment ->
            val item = segment as dev.ffmpegkit.whisper.WhisperSegment

            output.append(index + 1)
            output.append('\n')

            output.append(formatTime(item.startMs))
            output.append(" --> ")
            output.append(formatTime(item.endMs))
            output.append('\n')

            output.append(item.text.trim())
            output.append("\n\n")
        }

        if (output.isEmpty()) {
            throw Exception("Whisper heç bir subtitr hissəsi qaytarmadı.")
        }

        return output.toString()
    }

    private fun formatTime(milliseconds: Long): String {
        val ms = milliseconds.coerceAtLeast(0L)

        val hours = ms / 3_600_000
        val minutes = (ms % 3_600_000) / 60_000
        val seconds = (ms % 60_000) / 1_000
        val millis = ms % 1_000

        return String.format(
            Locale.US,
            "%02d:%02d:%02d,%03d",
            hours,
            minutes,
            seconds,
            millis
        )
    }

    private fun quote(path: String): String {
        return "'" + path.replace("'", "'\\''") + "'"
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
