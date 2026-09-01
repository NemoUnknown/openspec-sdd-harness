package dev.sdd.harness.core.error

public enum class FailureCode {
    CHANGE_NOT_FOUND,
    NO_ACTION_AVAILABLE,
    EXECUTION_NOT_FOUND,
    EXECUTION_ALREADY_COMPLETED,
    EXECUTION_ID_MISMATCH,
    ROLE_OUTPUT_INVALID,
    AGENT_CAPABILITY_MISMATCH,
    IO_FAILURE,
    INVALID_IDENTIFIER,
    RUNTIME_DATA_INVALID,
    RUNTIME_CONFLICT,
    NO_SUPPORTED_AGENT_FOUND,
    AGENT_DETECTION_FAILED,
    INTEGRATION_CONFLICT,
    INTEGRATION_DRIFT,
    INTEGRATION_DATA_INVALID,
}

public data class SddFailure(
    val code: FailureCode,
    val message: String,
)

public sealed interface SddResult<out T> {
    public data class Success<T>(val value: T) : SddResult<T>
    public data class Failure(val failure: SddFailure) : SddResult<Nothing>
}
