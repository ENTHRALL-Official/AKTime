package ru.aktime.core.files

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.nio.ByteOrder

internal const val MODEL = "vosk-model-small-ru-0.22"
internal const val CHECKSUM = "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4"
fun isVoice(id: String) = id.substringAfterLast('.') in listOf("m4a","mp3","ogg","flac","wav")

internal suspend fun unpackVerifiedVoiceModel(context: Context, archive: File) {
    check(archive.valid(voiceArchive.size, CHECKSUM)) { "Словарь повреждён" }
    val destination = Pack.VOICE.data(context)
    val stage = File(context.noBackupFilesDir, "$MODEL.install")
    try {
        check(stage.deleteRecursively())
        java.util.zip.ZipFile(archive).use { zip ->
            for (part in modelFiles) {
                currentCoroutineContext().ensureActive()
                val entry = requireNotNull(zip.getEntry("$MODEL/${part.name}"))
                val target = File(stage, part.name)
                target.parentFile!!.mkdirs()
                zip.getInputStream(entry).use { source -> target.outputStream().use { source.copyTo(it) } }
                check(target.valid(part.size,part.sha))
            }
        }
        File(stage, "ready").writeText(CHECKSUM)
        check(destination.deleteRecursively() && stage.renameTo(destination))
    } finally { stage.deleteRecursively() }
}

internal suspend fun transcribe(context: Context, file: File): String = Pack.VOICE.lock.withLock {
    NativeBridge.prepare(context, Pack.VOICE)
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.path)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: error("Не найдена звуковая дорожка")
        extractor.selectTrack(track)
        val input = extractor.getTrackFormat(track)
        val decoder = MediaCodec.createDecoderByType(requireNotNull(input.getString(MediaFormat.KEY_MIME)))
        try {
            decoder.configure(input,null,null,0)
            decoder.start()
            Model(File(context.noBackupFilesDir,MODEL).path).use { model ->
                Recognizer(model,16000f).use { speech -> processAudio(extractor,decoder,speech,input) }
            }
        } finally { decoder.release() }
    } finally { extractor.release() }
}

private suspend fun processAudio(extractor: MediaExtractor, decoder: MediaCodec, speech: Recognizer,
                                 format: MediaFormat): String = withTimeout(180000L) {
    val result = StringBuilder()
    var eos = false
    val info = MediaCodec.BufferInfo()
    var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    var phase = 0
    var frames = 0
    while (true) {
        ensureActive()
        if (!eos) {
            val index = decoder.dequeueInputBuffer(10000)
            if (index >= 0) {
                val n = extractor.readSampleData(requireNotNull(decoder.getInputBuffer(index)),0)
                eos = n < 0
                decoder.queueInputBuffer(index,0,n.coerceAtLeast(0),extractor.sampleTime.coerceAtLeast(0),
                    if (eos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                if (!eos) extractor.advance()
            }
        }
        val out = decoder.dequeueOutputBuffer(info,10000)
        if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            val fmt = decoder.outputFormat
            channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            require(!fmt.containsKey(MediaFormat.KEY_PCM_ENCODING) ||
                fmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_16BIT) { "Нужна запись PCM 16 бит" }
        }
        if (out < 0) continue
        try {
            if (info.size > 0) {
                require(rate in 8000..192000 && channels in 1..8) { "Неизвестная частота или число каналов" }
                val pcm = requireNotNull(decoder.getOutputBuffer(out)).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val mono = ShortArray(pcm.remaining()*2+2)
                var length = 0
                while (pcm.remaining() >= channels) {
                    var value = 0
                    repeat(channels) { value += pcm.get().toInt() }
                    phase += 16000
                    while (phase >= rate) {
                        mono[length++] = (value / channels).toShort()
                        phase -= rate
                    }
                }
                frames += length
                require(frames <= 16_000*300) { "Выберите запись до пяти минут" }
                if (length > 0 && speech.acceptWaveForm(mono,length)) result.appendLine(JSONObject(speech.result).optString("text"))
            }
        } finally { decoder.releaseOutputBuffer(out,false) }
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
    }
    result.append(JSONObject(speech.finalResult).optString("text")).toString()
}
