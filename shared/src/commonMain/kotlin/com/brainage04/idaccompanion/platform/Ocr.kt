package com.brainage04.idaccompanion.platform

import kotlinx.coroutines.flow.Flow

interface PhotoPicker {
    val photos: Flow<suspend () -> ByteArray>
    fun choose()
}

class PhotoException(message: String, cause: Throwable? = null) : Exception(message, cause)

typealias TextRecognizer = suspend (ByteArray) -> List<String>

expect val platformOcr: TextRecognizer?
