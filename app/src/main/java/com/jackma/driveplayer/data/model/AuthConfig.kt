package com.jackma.driveplayer.data.model

enum class RedirectMode {
    LOOPBACK,
    CUSTOM_SCHEME
}

data class OAuthConfig(
    val clientId: String,
    val clientSecret: String = "",
    val redirectMode: RedirectMode = RedirectMode.CUSTOM_SCHEME
)

sealed class AuthState {
    data object SignedOut : AuthState()
    data object SigningIn : AuthState()
    data class SignedIn(val email: String?) : AuthState()
    data class Error(val message: String) : AuthState()
}
