package com.billsnap.ui

import android.app.Application
import android.content.Context
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.billsnap.data.Bill
import com.billsnap.data.BillDatabase
import com.billsnap.data.BillRepository
import com.billsnap.ocr.BillTextParser
import com.billsnap.ocr.ParsedBill
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class BillViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = BillRepository(BillDatabase.get(app).billDao())
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    val bills: Flow<List<Bill>> = repo.observeAll()
    val categories: Flow<List<String>> = repo.observeCategories()

    private val _parsing = MutableStateFlow(false)
    val parsing = _parsing.asStateFlow()

    private val _lastParsed = MutableStateFlow<ParsedBill?>(null)
    val lastParsed = _lastParsed.asStateFlow()

    private val _lastRawText = MutableStateFlow<String?>(null)
    val lastRawText = _lastRawText.asStateFlow()

    private val _lastImagePath = MutableStateFlow<String?>(null)
    val lastImagePath = _lastImagePath.asStateFlow()

    fun clearDraft() {
        _lastParsed.value = null
        _lastImagePath.value = null
        _lastRawText.value = null
    }

    fun processImage(context: Context, path: String) {
        _lastParsed.value = null
        _lastImagePath.value = null
        _lastRawText.value = null
        viewModelScope.launch {
            _parsing.value = true
            try {
                val bitmap = BitmapFactory.decodeFile(path)
                    ?: throw IllegalStateException("Could not decode image")
                val rotation = runCatching {
                    val exif = ExifInterface(path)
                    when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270
                        else -> 0
                    }
                }.getOrDefault(0)
                val image = InputImage.fromBitmap(bitmap, rotation)
                val text = suspendCancellableCoroutine<String> { cont ->
                    recognizer.process(image)
                        .addOnSuccessListener { cont.resume(it.text) }
                        .addOnFailureListener { cont.resumeWithException(it) }
                }
                _lastRawText.value = text
                _lastParsed.value = BillTextParser.parse(text)
                _lastImagePath.value = path
            } catch (t: Throwable) {
                _lastParsed.value = ParsedBill()
                _lastImagePath.value = path
                _lastRawText.value = null
            } finally {
                _parsing.value = false
            }
        }
    }

    suspend fun getById(id: Long): Bill? = repo.getById(id)

    fun save(bill: Bill, onSaved: (Long) -> Unit = {}) {
        viewModelScope.launch { onSaved(repo.upsert(bill)) }
    }

    fun delete(bill: Bill) { viewModelScope.launch { repo.delete(bill) } }
    fun markPaid(bill: Bill) { viewModelScope.launch { repo.markPaid(bill) } }
    fun snooze(bill: Bill, days: Int) { viewModelScope.launch { repo.snooze(bill, days) } }
    suspend fun undoPaid(bill: Bill) { repo.upsert(bill) }
}
