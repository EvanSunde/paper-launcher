package app.atmos

import androidx.test.core.app.ApplicationProvider
import app.atmos.ai.AiRouter
import app.atmos.ai.ClaudeCloud
import app.atmos.data.ClockMode
import app.atmos.data.GlowSource
import com.anthropic.core.jsonMapper
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Checks the Claude request body without a network, and the local fallbacks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AiTest {
    private val router get() = ApplicationProvider.getApplicationContext<AtmosApp>().ai

    @Test fun claudeRequestShape() {
        val cloud = ClaudeCloud { "unused" }
        val p = cloud.params(ClaudeCloud.Model.Opus, "sys", "hello", router.commandSchema)
        val body = JSONObject(jsonMapper().writeValueAsString(p._body()))
        assertEquals("claude-opus-5-5", body.getString("model"))
        assertEquals("default", body.getString("fallbacks"))
        assertEquals("low", body.getJSONObject("output_config").getString("effort"))
        val format = body.getJSONObject("output_config").getJSONObject("format")
        assertEquals("json_schema", format.getString("type"))
        assertEquals(false, format.getJSONObject("schema").getBoolean("additionalProperties"))
        assertFalse(body.has("thinking")) // Opus 5.5 always thinks; effort is the control
        assertEquals("hello", body.getJSONArray("messages").getJSONObject(0).getString("content"))
        assertTrue(p._headers().values("anthropic-beta").joinToString().contains("server-side-fallback-2026-07-01"))

        val haiku = JSONObject(jsonMapper().writeValueAsString(cloud.params(ClaudeCloud.Model.Haiku, "s", "u", null)._body()))
        assertFalse(haiku.has("fallbacks"))
        assertFalse(haiku.getJSONObject("output_config").has("format"))
        println("Claude request: $body")
    }

    @Test fun localMoodFallback() {
        val r = router
        assertEquals(ClockMode.Subtle, r.localMood("deep work focus").clockMode)
        assertEquals(GlowSource.App, r.localMood("neon party").glowSource)
        assertEquals("Cozy Rainy", r.localMood("cozy rainy sunday").name)
    }

    @Test fun parsesJsonInsideProse() {
        val j = router.parseJson("Sure! {\"action\":\"timer\",\"minutes\":5} hope that helps")
        assertNotNull(j); assertEquals(5, j!!.getInt("minutes"))
    }

    @Test fun localOnlyByDefault() {
        assertEquals(AiRouter.Provider.Local, router.provider())
        assertFalse(router.canSummarize())
        assertFalse(router.looksLikeRequest("remind me to call mom at 7"))
    }
}
