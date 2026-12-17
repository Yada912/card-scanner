package io.github.yada912.cardscanner.model

import kotlinx.serialization.Serializable

/**
 * Standard return wrapper for all YanNFC Multi Tool system endpoint calls.
 *
 * UI layers can exhaustively switch on [Success] and [Failure] without
 * catching unexpected NFC or I/O exceptions.
 */
sealed class SystemResult<out T> {
    data class Success<out T>(val data: T) : SystemResult<T>()
    data class Failure(val error: SystemError) : SystemResult<Nothing>()

    val isSuccess: Boolean get() = this is Success
    val isFailure: Boolean get() = this is Failure

    fun getOrNull(): T? = (this as? Success)?.data

    fun errorOrNull(): SystemError? = (this as? Failure)?.error

    inline fun <R> map(transform: (T) -> R): SystemResult<R> = when (this) {
        is Success -> Success(transform(data))
        is Failure -> this
    }

    inline fun <R> flatMap(transform: (T) -> SystemResult<R>): SystemResult<R> = when (this) {
        is Success -> transform(data)
        is Failure -> this
    }

    inline fun onSuccess(block: (T) -> Unit): SystemResult<T> {
        if (this is Success) block(data)
        return this
    }

    inline fun onFailure(block: (SystemError) -> Unit): SystemResult<T> {
        if (this is Failure) block(error)
        return this
    }

    companion object {
        fun <T> success(data: T): SystemResult<T> = Success(data)

        fun failure(
            code: ErrorCode,
            message: String,
            causeMessage: String? = null,
            recoverable: Boolean = true,
            details: Map<String, String> = emptyMap(),
        ): SystemResult<Nothing> = Failure(
            SystemError(
                code = code,
                message = message,
                causeMessage = causeMessage,
                recoverable = recoverable,
                details = details,
            )
        )
    }
}

@Serializable
data class SystemError(
    val code: ErrorCode,
    val message: String,
    val causeMessage: String? = null,
    val recoverable: Boolean = true,
    val details: Map<String, String> = emptyMap(),
)

@Serializable
enum class ErrorCode {
    NFC_UNSUPPORTED,
    NFC_DISABLED,
    HCE_UNSUPPORTED,
    TAG_LOST,
    TAG_READ_ONLY,
    TAG_CAPACITY_EXCEEDED,
    MIFARE_CLASSIC_UNSUPPORTED,
    AUTH_FAILED,
    VALIDATION_FAILED,
    UNSAFE_OPERATION_BLOCKED,
    CARD_NOT_FOUND,
    COLLECTION_NOT_FOUND,
    SLOT_INVALID,
    EXPORT_FAILED,
    IMPORT_INVALID_FORMAT,
    IMPORT_CHECKSUM_MISMATCH,
    IMPORT_DECRYPTION_FAILED,
    EMULATION_UNSUPPORTED_FOR_CARD,
    ACTIVITY_NOT_ATTACHED,
    IO_ERROR,
    INTERNAL_ERROR,
}
