package net.neet.zoom.core.common

sealed class Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>()
    data class Err(val message: String, val cause: Throwable? = null, val code: String = "") : Outcome<Nothing>()

    val isOk: Boolean get() = this is Ok
}

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> = when (this) {
    is Outcome.Ok -> Outcome.Ok(transform(value))
    is Outcome.Err -> this
}

inline fun <T> Outcome<T>.getOrElse(fallback: (Outcome.Err) -> T): T = when (this) {
    is Outcome.Ok -> value
    is Outcome.Err -> fallback(this)
}
