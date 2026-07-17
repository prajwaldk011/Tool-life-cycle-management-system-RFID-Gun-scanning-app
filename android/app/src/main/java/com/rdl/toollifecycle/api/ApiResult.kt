package com.rdl.toollifecycle.api

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Error(val message: String, val code: Int = -1) : ApiResult<Nothing>()
    object Loading : ApiResult<Nothing>()
}

suspend fun <T> safeApiCall(call: suspend () -> retrofit2.Response<com.rdl.toollifecycle.models.ApiResponse<T>>): ApiResult<T> {
    return try {
        val response = call()
        if (response.isSuccessful) {
            val body = response.body()
            if (body != null && body.success) {
                ApiResult.Success(body.data!!)
            } else {
                ApiResult.Error(body?.message ?: "Unknown error", response.code())
            }
        } else {
            ApiResult.Error("HTTP ${response.code()}: ${response.message()}", response.code())
        }
    } catch (e: Exception) {
        ApiResult.Error(e.message ?: "Network error")
    }
}

suspend fun <T> safeRawApiCall(call: suspend () -> retrofit2.Response<T>): ApiResult<T> {
    return try {
        val response = call()
        if (response.isSuccessful) {
            val body = response.body()
            if (body != null) {
                ApiResult.Success(body)
            } else {
                ApiResult.Error("Empty response", response.code())
            }
        } else {
            ApiResult.Error("HTTP ${response.code()}: ${response.message()}", response.code())
        }
    } catch (e: Exception) {
        ApiResult.Error(e.message ?: "Network error")
    }
}
