package com.lifestyletracker.ai

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SharedMemory
import android.os.SystemClock
import android.system.OsConstants
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message as AiMessage
import com.google.ai.edge.litertlm.SamplerConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.lifestyletracker.logic.Finds
import com.lifestyletracker.logic.Neat
import com.lifestyletracker.logic.PhotoWords
import com.lifestyletracker.logic.Speech
import com.lifestyletracker.logic.WeekWords
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.ByteOrder

class AiException(message: String) : Exception(message)
data class Heard(val text: String, val loadMs: Long, val runMs: Long)

/**
 * Runs one model for one job, in a process of its own. When the job is over the process ends,
 * which is the surest way to give all of its memory back to the phone.
 */
class AiService : Service() {
    private val thread = HandlerThread("ai").apply { start() }
    private val messenger by lazy { Messenger(Handler(thread.looper) { work(it); true }) }

    override fun onBind(intent: Intent?): IBinder = messenger.binder
    override fun onDestroy() { super.onDestroy(); Process.killProcess(Process.myPid()) }

    private fun work(m: Message) {
        val reply = m.replyTo; val b = m.data.apply { classLoader = AiService::class.java.classLoader }
        val answer = Bundle()
        try {
            if (b.getString(JOB) == PHOTO) {
                val photo = b.getParcelable(SOUND, SharedMemory::class.java)!!.let { mem ->
                    val map = mem.mapReadOnly()
                    try { ByteArray(b.getInt(COUNT)).also { map.get(it) } } finally { SharedMemory.unmap(map); mem.close() }
                }
                answer.putString(TEXT, look(photo, b.getBoolean(GRAPHICS)))
            } else if (b.getString(ROUGH) != null) {
                val start = SystemClock.elapsedRealtime()
                answer.putString(TEXT, write(b.getString(ROUGH)!!, b.getBoolean(GRAPHICS), b.getString(JOB) ?: NEAT))
                Log.i("LifestyleTracker", "Wrote in ${SystemClock.elapsedRealtime() - start} ms")
            } else {
                val sound = b.getParcelable(SOUND, SharedMemory::class.java)!!.let { mem ->
                    val map = mem.mapReadOnly()
                    try { ShortArray(b.getInt(COUNT)).also { map.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) } }
                    finally { SharedMemory.unmap(map); mem.close() }
                }
                val heard = hear(this, SpeechModel.valueOf(b.getString(MODEL)!!), sound)
                answer.putString(TEXT, heard.text); answer.putLong(LOAD, heard.loadMs); answer.putLong(RUN, heard.runMs)
            }
        } catch (e: Throwable) {
            Log.w("LifestyleTracker", "Model failed: ${e.javaClass.simpleName}")
            if (com.lifestyletracker.BuildConfig.DEBUG) Log.w("LifestyleTracker", "Details, only in the test app: ${e.message}")
            answer.putString(ERROR, when {
                b.getString(MODEL) == SpeechModel.GEMMA_GPU.name || b.getBoolean(GRAPHICS) -> "it can't use this phone's graphics chip."
                e is OutOfMemoryError -> "the phone ran out of memory."
                else -> "it couldn't handle this."
            })
        }
        runCatching { reply.send(Message.obtain().apply { data = answer }) }
    }

    private var writer: Engine? = null

    /** Makes one piece of text neat, lists what is in it, or puts a week into words. The model stays loaded until this session ends. */
    private fun write(rough: String, graphics: Boolean, job: String): String {
        val (rules, examples) = when (job) { FIND -> Finds.RULES to Finds.EXAMPLES; WEEK -> WeekWords.RULES to WeekWords.EXAMPLES; else -> Neat.RULES to listOf(Neat.EXAMPLE_ROUGH to Neat.EXAMPLE_NEAT) }
        val engine = writer ?: Engine(EngineConfig(modelPath = Models.file(this, ModelPack.GEMMA, ModelPack.GEMMA.files[0]).path,
            backend = if (graphics) Backend.GPU() else Backend.CPU(THREADS), maxNumTokens = 4096, cacheDir = cache(this).path)).also { it.initialize(); writer = it }
        val config = ConversationConfig(
            systemInstruction = Contents.of(rules),
            initialMessages = examples.flatMap { (user, model) -> listOf(AiMessage.user(user), AiMessage.model(model)) },
            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0))
        return engine.createConversation(config).use { talk -> talk.sendMessage(rough).contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text } }
    }

    /** Reads one photo. The model gives the photo first and the question second, as Google advises. */
    @OptIn(ExperimentalApi::class)
    private fun look(jpeg: ByteArray, graphics: Boolean): String {
        ExperimentalFlags.visualTokenBudget = PhotoWords.DETAIL
        val backend = if (graphics) Backend.GPU() else Backend.CPU(THREADS)
        return Engine(EngineConfig(modelPath = Models.file(this, ModelPack.GEMMA, ModelPack.GEMMA.files[0]).path, backend = backend, visionBackend = backend,
            maxNumTokens = 4096, maxNumImages = 1, cacheDir = cache(this).path)).use { engine ->
            engine.initialize()
            engine.createConversation(ConversationConfig(samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0))).use { talk ->
                talk.sendMessage(Contents.of(Content.ImageBytes(jpeg), Content.Text(PhotoWords.PROMPT))).contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
            }
        }
    }

    companion object {
        private const val SOUND = "sound"; private const val COUNT = "count"; private const val MODEL = "model"
        private const val TEXT = "text"; private const val LOAD = "load"; private const val RUN = "run"; private const val ERROR = "error"
        private const val ROUGH = "rough"; private const val GRAPHICS = "graphics"; private const val JOB = "job"
        private const val NEAT = "neat"; private const val FIND = "find"; private const val WEEK = "week"; private const val PHOTO = "photo"
        private const val THREADS = 4
        private const val PROMPT = "Transcribe the following speech segment in English. Write exactly the words that are spoken, and output only the transcription, with no newlines."
        /** One model at a time, or the phone runs out of memory. */
        private val one = Mutex()

        fun cache(c: Context) = File(c.cacheDir, "ai").apply { mkdirs() }

        /** The connection to the AI process. It is one model for one session, and the process ends with it. */
        class Session internal constructor(private val c: Context) {
            private val service = CompletableDeferred<Messenger>()
            private val crashed get() = AiException("it stopped unexpectedly. The phone may have run out of memory.")
            @Volatile private var waiting: CompletableDeferred<Bundle>? = null
            private fun lost() { service.completeExceptionally(crashed); gone = true; waiting?.completeExceptionally(crashed) }
            @Volatile private var gone = false
            private val link = object : ServiceConnection {
                override fun onServiceConnected(n: ComponentName, binder: IBinder) { service.complete(Messenger(binder)) }
                override fun onServiceDisconnected(n: ComponentName) = lost()
                override fun onBindingDied(n: ComponentName) = lost()
            }

            internal fun open() { if (!c.bindService(Intent(c, AiService::class.java), link, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)) throw AiException("The AI part of the app can't start.") }
            internal fun close() { runCatching { c.unbindService(link) } }

            internal suspend fun ask(request: Bundle, limitMs: Long): Bundle {
                val result = CompletableDeferred<Bundle>(); waiting = result
                val back = Messenger(Handler(Looper.getMainLooper()) { m -> result.complete(Bundle(m.data)); true })
                return withTimeoutOrNull(limitMs) {
                    val to = service.await()
                    if (gone || runCatching { to.send(Message.obtain().apply { replyTo = back; data = request }) }.isFailure) throw crashed
                    result.await()
                }?.also { b -> b.getString(ERROR)?.let { throw AiException(it) } } ?: throw AiException("it took too long, so it was stopped.")
            }

            /** Makes a whole note neat, in parts if it is long. */
            suspend fun tidy(rough: String, graphics: Boolean): String =
                Neat.split(rough).map { part -> Neat.clean(ask(Bundle().apply { putString(ROUGH, part); putBoolean(GRAPHICS, graphics) }, 300_000L).getString(TEXT).orEmpty()) }
                    .filter { it.isNotEmpty() }.joinToString("\n\n")

            /** Puts the finished facts of a week into sentences. See WeekWords. */
            suspend fun week(facts: String, graphics: Boolean): String =
                WeekWords.clean(ask(Bundle().apply { putString(ROUGH, facts); putBoolean(GRAPHICS, graphics); putString(JOB, WEEK) }, 300_000L).getString(TEXT).orEmpty())

            /** Lists the tasks, reminders and activities in a note, one per line. See Finds. */
            suspend fun find(rough: String, graphics: Boolean): String =
                Neat.split(rough).map { part -> ask(Bundle().apply { putString(ROUGH, part); putBoolean(GRAPHICS, graphics); putString(JOB, FIND) }, 300_000L).getString(TEXT).orEmpty() }.joinToString("\n")
        }

        private suspend fun <T> session(c: Context, block: suspend Session.() -> T): T = one.withLock {
            val s = Session(c.applicationContext)
            try { s.open(); s.block() }
            finally { withContext(NonCancellable) { s.close(); delay(300) } } // Lets the old process end before a new one starts.
        }

        suspend fun <T> writing(c: Context, block: suspend Session.() -> T): T {
            if (!Models.installed(c, ModelPack.GEMMA)) throw AiException("Gemma isn't installed.")
            return session(c, block)
        }

        /** Sends the sound to the AI process and waits for the words. */
        suspend fun transcribe(c: Context, model: SpeechModel, sound: ShortArray): Heard {
            if (!Models.installed(c, model.pack)) throw AiException("${model.pack.label} isn't installed.")
            if (sound.isEmpty()) throw AiException("There is no sound in this recording.")
            val memory = SharedMemory.create("sound", sound.size * 2)
            try {
                memory.mapReadWrite().let { it.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(sound); SharedMemory.unmap(it) }
                memory.setProtect(OsConstants.PROT_READ)
                return session(c) {
                    // Ten times as long as the recording, and at least five minutes.
                    val b = ask(Bundle().apply { putParcelable(SOUND, memory); putInt(COUNT, sound.size); putString(MODEL, model.name) }, maxOf(300_000L, sound.size * 10_000L / Speech.RATE))
                    Heard(b.getString(TEXT).orEmpty(), b.getLong(LOAD), b.getLong(RUN))
                }
            } finally { memory.close() }
        }

        /** Sends a photo to the AI process and waits for what Gemma reads in it. */
        suspend fun photo(c: Context, jpeg: ByteArray, graphics: Boolean): String {
            val memory = SharedMemory.create("photo", jpeg.size)
            try {
                memory.mapReadWrite().let { it.put(jpeg); SharedMemory.unmap(it) }
                memory.setProtect(OsConstants.PROT_READ)
                return writing(c) { PhotoWords.clean(ask(Bundle().apply { putParcelable(SOUND, memory); putInt(COUNT, jpeg.size); putString(JOB, PHOTO); putBoolean(GRAPHICS, graphics) }, 300_000L).getString(TEXT).orEmpty()) }
            } finally { memory.close() }
        }

        private fun hear(c: Context, model: SpeechModel, sound: ShortArray): Heard {
            val parts = Speech.split(sound)
            fun path(i: Int) = Models.file(c, model.pack, model.pack.files[i]).path
            val start = SystemClock.elapsedRealtime()
            return when (model) {
                SpeechModel.WHISPER, SpeechModel.PARAKEET -> {
                    val config = if (model == SpeechModel.WHISPER) OfflineModelConfig(whisper = OfflineWhisperModelConfig(encoder = path(0), decoder = path(1)), tokens = path(2), modelType = "whisper", numThreads = THREADS)
                    else OfflineModelConfig(transducer = OfflineTransducerModelConfig(encoder = path(0), decoder = path(1), joiner = path(2)), tokens = path(3), modelType = "nemo_transducer", numThreads = THREADS)
                    // null means: read the files from storage, not from inside the app.
                    val recognizer = OfflineRecognizer(null, OfflineRecognizerConfig(modelConfig = config))
                    val loaded = SystemClock.elapsedRealtime()
                    val text = Speech.join(parts.map { p ->
                        val stream = recognizer.createStream()
                        stream.acceptWaveform(FloatArray(p.last - p.first + 1) { sound[p.first + it] / 32768f }, Speech.RATE)
                        recognizer.decode(stream)
                        recognizer.getResult(stream).text.also { stream.release() }
                    })
                    val done = SystemClock.elapsedRealtime()
                    recognizer.release()
                    Heard(text, loaded - start, done - loaded)
                }
                SpeechModel.GEMMA, SpeechModel.GEMMA_GPU -> {
                    val backend = if (model == SpeechModel.GEMMA) Backend.CPU(THREADS) else Backend.GPU()
                    Engine(EngineConfig(modelPath = path(0), backend = backend, audioBackend = Backend.CPU(THREADS), maxNumTokens = 2048, cacheDir = cache(c).path)).use { engine ->
                        engine.initialize()
                        val loaded = SystemClock.elapsedRealtime()
                        val text = Speech.join(parts.map { p ->
                            // Always the likeliest word, so the same recording gives the same text.
                            engine.createConversation(ConversationConfig(samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0))).use { talk ->
                                talk.sendMessage(Contents.of(Content.AudioBytes(Speech.wav(sound, p)), Content.Text(PROMPT)))
                                    .contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                            }
                        })
                        Heard(text, loaded - start, SystemClock.elapsedRealtime() - loaded)
                    }
                }
            }
        }
    }
}
