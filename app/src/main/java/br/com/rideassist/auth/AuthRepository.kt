package br.com.rideassist.auth

import android.content.Context
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.bearerAuth
import io.ktor.http.contentType
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val SUPABASE_URL = "https://oisgucvethgscaejlkes.supabase.co"
private const val SUPABASE_PUBLISHABLE_KEY = "sb_publishable_vbbQuv-ecg9GibSTZuuBhg_0OomF4Q-"

@Serializable
data class SubscriptionRow(
    @SerialName("status") val status: String,
    @SerialName("trial_ends_at") val trialEndsAt: String,
    @SerialName("current_period_end") val currentPeriodEnd: String? = null
)

data class AccessState(val allowed: Boolean, val message: String, val trialEndsAt: String? = null)

data class QrCheckout(val orderId: String, val qrData: String, val amount: String, val currency: String, val expiresAt: String)

class AuthRepository(context: Context) {
    val client = createSupabaseClient(SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY) {
        install(Auth)
        install(Postgrest)
    }

    suspend fun signUp(email: String, password: String) = withContext(Dispatchers.IO) {
        require(email.isNotBlank() && password.length >= 8) { "Informe um e-mail válido e senha com pelo menos 8 caracteres." }
        client.auth.signUpWith(Email) {
            this.email = email.trim()
            this.password = password
        }
    }

    suspend fun signIn(email: String, password: String) = withContext(Dispatchers.IO) {
        client.auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
    }

    suspend fun signOut() = withContext(Dispatchers.IO) { client.auth.signOut() }

    suspend fun createSubscriptionCheckout(): String = withContext(Dispatchers.IO) {
        val session = client.auth.currentSessionOrNull()
            ?: throw IllegalStateException("Sua sessão expirou. Entre novamente.")
        val http = HttpClient(Android)
        try {
            val response = http.post("$SUPABASE_URL/functions/v1/create-subscription") {
                bearerAuth(session.accessToken)
                header("apikey", SUPABASE_PUBLISHABLE_KEY)
                contentType(ContentType.Application.Json)
                setBody("{}")
            }
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) {
                val message = runCatching { Json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
                throw IllegalStateException(message ?: "Não foi possível iniciar a assinatura.")
            }
            Json.parseToJsonElement(body).jsonObject["checkout_url"]?.jsonPrimitive?.content
                ?: throw IllegalStateException("O servidor não retornou o link de pagamento.")
        } finally { http.close() }
    }

    suspend fun createQrCheckout(): QrCheckout = withContext(Dispatchers.IO) {
        val session = client.auth.currentSessionOrNull()
            ?: throw IllegalStateException("Sua sessão expirou. Entre novamente.")
        val requestId = java.util.UUID.randomUUID().toString()
        val http = HttpClient(Android)
        try {
            val response = http.post("$SUPABASE_URL/functions/v1/create-qr-order") {
                bearerAuth(session.accessToken)
                header("apikey", SUPABASE_PUBLISHABLE_KEY)
                contentType(ContentType.Application.Json)
                setBody("""{"request_id":"$requestId"}""")
            }
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) {
                val message = runCatching { Json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
                throw IllegalStateException(message ?: "Não foi possível criar o QR de pagamento.")
            }
            val json = Json.parseToJsonElement(body).jsonObject
            QrCheckout(
                orderId = json["order_id"]?.jsonPrimitive?.content ?: error("ID do pedido ausente."),
                qrData = json["qr_data"]?.jsonPrimitive?.content ?: error("Código QR ausente."),
                amount = json["amount"]?.jsonPrimitive?.content ?: "9.99",
                currency = json["currency"]?.jsonPrimitive?.content ?: "BRL",
                expiresAt = json["expires_at"]?.jsonPrimitive?.content ?: error("Validade do QR ausente."),
            )
        } finally { http.close() }
    }

    suspend fun accessState(): AccessState = withContext(Dispatchers.IO) {
        val user = client.auth.currentUserOrNull()
            ?: return@withContext AccessState(false, "Entre na sua conta para verificar o acesso.")
        val rows = client.from("user_subscriptions").select(
            columns = Columns.list("status", "trial_ends_at", "current_period_end")
        ) {
            filter { eq("user_id", user.id) }
        }.decodeList<SubscriptionRow>()
        val subscription = rows.firstOrNull()
            ?: return@withContext AccessState(false, "Não encontramos uma assinatura para esta conta.")
        val now = Instant.now()
        val trialEnd = runCatching { Instant.parse(subscription.trialEndsAt) }.getOrNull()
        val periodEnd = subscription.currentPeriodEnd?.let { runCatching { Instant.parse(it) }.getOrNull() }
        val allowed = (subscription.status == "trialing" && trialEnd?.isAfter(now) == true) ||
            (subscription.status == "active" && periodEnd?.isAfter(now) == true)
        val message = when {
            allowed && subscription.status == "trialing" -> "Teste grátis ativo até " + subscription.trialEndsAt + "."
            allowed -> "Assinatura ativa."
            subscription.status == "past_due" -> "Pagamento pendente. Regularize sua assinatura."
            else -> "Seu período de teste ou assinatura expirou."
        }
        AccessState(allowed, message, subscription.trialEndsAt)
    }

    fun isSignedIn(): Boolean = client.auth.currentUserOrNull() != null
}
