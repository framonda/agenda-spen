package app.agendapapel.recog

import android.util.Log
import app.agendapapel.ink.Stroke
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.Ink
import com.google.mlkit.vision.digitalink.RecognitionContext
import com.google.mlkit.vision.digitalink.WritingArea
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/** Reconocimiento de escritura a mano con ML Kit (español, funciona sin internet una vez bajado el modelo). */
class Recognizer {
    enum class State { UNKNOWN, DOWNLOADING, READY, ERROR }

    private val _state = MutableStateFlow(State.UNKNOWN)
    val state: StateFlow<State> = _state

    private val model: DigitalInkRecognitionModel? = runCatching {
        DigitalInkRecognitionModelIdentifier.fromLanguageTag("es")
            ?.let { DigitalInkRecognitionModel.builder(it).build() }
    }.getOrNull()

    private var recognizer: DigitalInkRecognizer? = null
    private val lock = Mutex()

    suspend fun ensureModel(): Boolean = lock.withLock {
        val m = model ?: run { _state.value = State.ERROR; return false }
        if (recognizer != null) return true
        return try {
            val mgr = RemoteModelManager.getInstance()
            if (!mgr.isModelDownloaded(m).await()) {
                _state.value = State.DOWNLOADING
                mgr.download(m, DownloadConditions.Builder().build()).await()
            }
            recognizer = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(m).build())
            _state.value = State.READY
            true
        } catch (e: Exception) {
            Log.w("Recognizer", "No se pudo preparar el modelo", e)
            _state.value = State.ERROR
            false
        }
    }

    /** Devuelve los candidatos de texto, del más probable al menos probable. */
    suspend fun recognize(strokes: List<Stroke>, areaW: Float, areaH: Float): List<String> {
        if (strokes.isEmpty()) return emptyList()
        if (!ensureModel()) return emptyList()
        val r = recognizer ?: return emptyList()
        val ink = Ink.builder()
        for (s in strokes.sortedBy { it.startTime }) {
            val sb = Ink.Stroke.builder()
            for (i in 0 until s.size) {
                sb.addPoint(Ink.Point.create(s.x(i), s.y(i), s.startTime + s.t(i).toLong()))
            }
            ink.addStroke(sb.build())
        }
        val ctx = RecognitionContext.builder()
            .setPreContext("")
            .setWritingArea(WritingArea(areaW, areaH))
            .build()
        return try {
            r.recognize(ink.build(), ctx).await().candidates.map { it.text }
        } catch (e: Exception) {
            Log.w("Recognizer", "Falló el reconocimiento", e)
            emptyList()
        }
    }
}
