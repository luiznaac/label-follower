package com.rafaelfo.labelfollower.usecases

/**
 * The generic auth port behind the HTTP auth surface: whether an account is connected, the
 * connect/exchange and disconnect operations, and obtaining a fresh access token. The port
 * carries no account id and no vendor-specific token or account type.
 */
interface AuthGateway {

    fun isConnected(): Boolean

    fun hasPlaylistReadScopes(): Boolean

    fun connect(code: String, redirectUri: String)

    fun disconnect()

    fun getFreshAccessToken(): String
}
