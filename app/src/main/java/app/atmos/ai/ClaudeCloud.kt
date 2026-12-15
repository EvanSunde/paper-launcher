package app.atmos.ai

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration

/**
 * Claude through the official Anthropic Java SDK, with the user's own API key.
 * Requests are short (a summary, a mood, one command) so they run at low effort.
 */
class ClaudeCloud(private val keyProvider: () -> String?) {

    enum class Model(val id: String, val label: String) {
        Opus("claude-opus-5-5", "Claude Opus 5.5"),
        Sonnet("claude-sonnet-5-5", "Claude Sonnet 5.5"),
        Haiku("claude-haiku-5-5", "Claude Haiku 5.5"),
    }

    sealed interface Result {
        data class Ok(val text: String) : Result
        data class Failed(val reason: String) : Result
    }

    private var client: AnthropicClient? = null
    private var clientKey: String? = null

    private fun client(key: String): AnthropicClient {
        if (client == null || clientKey != key) {
            client?.close()
            client = AnthropicOkHttpClient.builder()
                .apiKey(key)
                .timeout(Duration.ofSeconds(60))
                .maxRetries(2)
                .build()
            clientKey = key
        }
        return client!!
    }

    /**
     * @param schema a JSON Schema object; when given, the reply is constrained to JSON matching it.
     */
    suspend fun ask(model: Model, system: String, user: String, schema: Map<String, Any>? = null): Result = withContext(Dispatchers.IO) {
        val key = keyProvider() ?: return@withContext Result.Failed("No API key saved")
        val params = params(model, system, user, schema)
        try {
            val msg = client(key).beta().messages().create(params)
            if (msg.stopReason().orElse(null) == BetaStopReason.REFUSAL) return@withContext Result.Failed("Claude declined this request")
            val text = msg.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("").trim()
            if (text.isEmpty()) Result.Failed("Empty reply") else Result.Ok(text)
        } catch (e: UnauthorizedException) {
            Result.Failed("The API key was not accepted")
        } catch (e: PermissionDeniedException) {
            Result.Failed("This key can't use ${model.label}")
        } catch (e: RateLimitException) {
            Result.Failed("Rate limited; try again in a minute")
        } catch (e: AnthropicServiceException) {
            Result.Failed("Claude API error ${e.statusCode()}")
        } catch (e: AnthropicIoException) {
            Result.Failed("No connection")
        } catch (e: Exception) {
            Result.Failed(e.message ?: "Request failed")
        }
    }

    /** The request exactly as sent; separate so tests can check its JSON without a network. */
    internal fun params(model: Model, system: String, user: String, schema: Map<String, Any>?): MessageCreateParams {
        val output = BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW)
        if (schema != null) {
            val s = BetaJsonOutputFormat.Schema.builder()
            schema.forEach { (k, v) -> s.putAdditionalProperty(k, JsonValue.from(v)) }
            output.format(BetaJsonOutputFormat.builder().schema(s.build()).build())
        }
        return MessageCreateParams.builder()
            .model(model.id)
            .maxTokens(4096L)
            .system(system)
            .outputConfig(output.build())
            .addUserMessage(user)
            .apply {
                // If a safety classifier declines, let the server retry on a suitable model.
                // Haiku has no server-side fallback.
                if (model != Model.Haiku) addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01).fallbacksDefault()
            }
            .build()
    }

    fun close() { client?.close(); client = null; clientKey = null }
}
