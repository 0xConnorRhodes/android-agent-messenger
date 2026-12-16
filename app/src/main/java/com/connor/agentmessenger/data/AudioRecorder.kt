package com.connor.agentmessenger.data

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.PowerManager
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Records a single voice memo to a WAV (PCM) file in the app's durable files
 * dir.
 *
 * WAV is the one format BOTH transcription providers accept directly with no
 * transcoding: Groq Whisper (whisper-large-v3-turbo) and OpenAI gpt-audio via
 * OpenRouter (whose `input_audio` accepts only `wav` and `mp3`). Recording PCM
 * here means the server never has to re-encode audio before sending it off.
 *
 * Mono, 16 kHz, 16-bit — the speech profile Whisper expects. A 44-byte WAV
 * header is written up front with zeroed sizes, PCM is streamed after it, and
 * the RIFF/data sizes are patched in on stop (standard trick: we don't know the
 * length until recording ends).
 *
 * Not thread-safe; call from a single thread (the ViewModel serializes use).
 */
class AudioRecorder(private val context: Context) {

    private var audioRecord: AudioRecord? = null
    private var outputFile: File? = null
    private var output: FileOutputStream? = null
    @Volatile private var running = false
    private var recordThread: Thread? = null
    private var dataBytes: Long = 0L
    private var wakeLock: PowerManager.WakeLock? = null

    /** Begin recording; returns the output file (null if setup failed). */
    fun start(): File? {
        if (audioRecord != null) return outputFile
        val file = File(context.filesDir, "voice_${System.currentTimeMillis()}.wav")
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf == AudioRecord.ERROR || minBuf == AudioRecord.ERROR_BAD_VALUE || minBuf <= 0) {
            return null
        }
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
        } catch (e: Exception) {
            return null
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { rec.release() }
            return null
        }
        val stream = try {
            FileOutputStream(file).also { it.write(wavHeader(0)) }
        } catch (e: Exception) {
            runCatching { rec.release() }
            return null
        }
        audioRecord = rec
        output = stream
        outputFile = file
        dataBytes = 0L
        running = true
        acquireWakeLock()
        rec.startRecording()
        recordThread = Thread({ readLoop(minBuf) }, "audio-recorder").apply { isDaemon = true; start() }
        return file
    }

    private fun readLoop(bufBytes: Int) {
        val buf = ShortArray(bufBytes / 2)
        val out = output ?: return
        val ar = audioRecord ?: return
        while (running) {
            val read = ar.read(buf, 0, buf.size)
            if (read > 0) {
                val bytes = ShortArray(read).also { System.arraycopy(buf, 0, it, 0, read) }
                // Convert little-endian PCM shorts to bytes and append.
                val bb = ByteBuffer.allocate(read * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (s in bytes) bb.putShort(s)
                try {
                    out.write(bb.array())
                    dataBytes += read * 2
                } catch (e: Exception) {
                    break
                }
            } else if (read == AudioRecord.ERROR_INVALID_OPERATION ||
                read == AudioRecord.ERROR_BAD_VALUE
            ) {
                break
            }
        }
    }

    /** Stop and finalize the recording; returns the file (null on failure). */
    fun stop(): File? {
        val rec = audioRecord ?: return null
        running = false
        audioRecord = null
        try { recordThread?.join(2000) } catch (_: InterruptedException) {}
        recordThread = null
        try { rec.stop() } catch (_: Exception) {}
        runCatching { rec.release() }
        val out = output
        output = null
        try {
            out?.flush()
            out?.close()
        } catch (_: Exception) {}
        val file = outputFile
        val result: File? = if (file != null && dataBytes > 0) {
            patchSizes(file, dataBytes)
            file
        } else {
            outputFile?.delete()
            null
        }
        outputFile = null
        releaseWakeLock()
        return result
    }

    /** Discard the current recording without producing a file. */
    fun cancel() {
        running = false
        audioRecord?.let { rec ->
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
        audioRecord = null
        try { recordThread?.join(1000) } catch (_: InterruptedException) {}
        recordThread = null
        output?.let { runCatching { it.close() } }
        output = null
        outputFile?.delete()
        outputFile = null
        releaseWakeLock()
    }

    companion object {
        const val SAMPLE_RATE = 16000
        private const val CHANNELS = 1
        private const val BITS_PER_SAMPLE = 16
        private const val HEADER_BYTES = 44

        /** 44-byte canonical WAV header; sizes are patched in on stop. */
        private fun wavHeader(dataLen: Long): ByteArray {
            val byteRate = SAMPLE_RATE * CHANNELS * BITS_PER_SAMPLE / 8
            val blockAlign = CHANNELS * BITS_PER_SAMPLE / 8
            val data = dataLen.toInt()
            val riff = (36 + dataLen).toInt()
            return ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .put('R'.code.toByte()).put('I'.code.toByte()).put('F'.code.toByte()).put('F'.code.toByte())
                .putInt(riff)
                .put('W'.code.toByte()).put('A'.code.toByte()).put('V'.code.toByte()).put('E'.code.toByte())
                .put('f'.code.toByte()).put('m'.code.toByte()).put('t'.code.toByte()).put(' '.code.toByte())
                .putInt(16)                 // PCM fmt chunk size
                .putShort(1)                // audioFormat = PCM
                .putShort(CHANNELS.toShort())
                .putInt(SAMPLE_RATE)
                .putInt(byteRate)
                .putShort(blockAlign.toShort())
                .putShort(BITS_PER_SAMPLE.toShort())
                .put('d'.code.toByte()).put('a'.code.toByte()).put('t'.code.toByte()).put('a'.code.toByte())
                .putInt(data)
                .array()
        }

        /** Patch the RIFF + data chunk sizes after the PCM body is written. */
        private fun patchSizes(file: File, dataLen: Long) {
            try {
                RandomAccessFile(file, "rw").use { raf ->
                    raf.seek(4)
                    raf.write(intLE(36 + dataLen))
                    raf.seek(40)
                    raf.write(intLE(dataLen))
                }
            } catch (_: Exception) {
                // Header stays zeroed; some players/providers tolerate it, and
                // the bytes are still a valid PCM stream. Not fatal.
            }
        }

        private fun intLE(v: Long): ByteArray =
            ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array()
    }

    // -- wake lock -----------------------------------------------------------

    /** Acquire a partial wake lock so the CPU keeps servicing AudioRecord even
     *  if the screen turns off mid-recording. Paired with keepScreenOn in the
     *  recording UI, this is what stops Android from muting the mic. */
    private fun acquireWakeLock() {
        releaseWakeLock()
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AgentMessenger:audio-recorder").also {
            it.setReferenceCounted(false)
            // 30-min hard cap: far beyond any sane voice memo, but guarantees we
            // can never leak a wake lock if a release is somehow missed.
            runCatching { it.acquire(30L * 60 * 1000) }
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { wl -> runCatching { if (wl.isHeld) wl.release() } }
        wakeLock = null
    }
}
