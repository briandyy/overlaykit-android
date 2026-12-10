package dev.overlaykit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SchemaTest {
    private val valid = """
    {
      "schemaVersion": 1,
      "categories": [{"id":"display", "labelKey":"cat.display"}],
      "features": [
        {"id":"enabled", "labelKey":"feature.enabled", "category":"display", "component":"toggle", "valueType":"boolean", "default":false, "quickAccess":true},
        {"id":"amount", "labelKey":"feature.amount", "category":"display", "component":"slider", "valueType":"number", "default":50,
         "constraints":{"min":0,"max":100,"step":1}, "commitPolicy":"onRelease", "requires":["enabled"], "pinnable":true},
        {"id":"quality", "labelKey":"feature.quality", "category":"display", "component":"dropdown", "valueType":"optionId", "default":"medium",
         "options":[{"id":"low","labelKey":"quality.low"},{"id":"medium","labelKey":"quality.medium"},{"id":"high","labelKey":"quality.high"}]}
      ]
    }
    """.trimIndent()

    private fun errors(json: String) = (SchemaParser.parse(json) as SchemaResult.Error).errors

    @Test
    fun specExampleParses() {
        val doc = (SchemaParser.parse(valid) as SchemaResult.Ok).document
        assertEquals(3, doc.features.size)
        val amount = doc.features[1]
        assertEquals(CommitPolicy.ON_RELEASE, amount.commitPolicy)
        assertEquals(listOf("enabled"), amount.requires)
        assertEquals(100.0, amount.numeric!!.max, 0.0)
        assertTrue(doc.features[0].quickAccess)
    }

    @Test
    fun incompatibleVersionRejected() {
        assertTrue(errors(valid.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"))[0].contains("Incompatible"))
    }

    @Test
    fun unknownComponentAndBadDefaultRejected() {
        assertTrue(errors(valid.replace("\"component\":\"toggle\"", "\"component\":\"script\"")).any { it.contains("unsupported component") })
        assertTrue(errors(valid.replace("\"default\":\"medium\"", "\"default\":\"ultra\"")).any { it.contains("invalid default") })
        assertTrue(errors(valid.replace("\"default\":50", "\"default\":500")).any { it.contains("default") })
    }

    @Test
    fun dependencyCycleDetected() {
        val cyc = valid.replace("\"quickAccess\":true}", "\"quickAccess\":true, \"requires\":[\"enabled\"]}")
        assertTrue(errors(cyc).any { it.contains("cycle") })
    }

    @Test
    fun unknownFieldsAreWarningsNotErrors() {
        val doc = (SchemaParser.parse(valid.replace("\"pinnable\":true", "\"pinnable\":true, \"onClick\":\"rm -rf\"")) as SchemaResult.Ok).document
        assertTrue(doc.warnings.any { it.contains("onClick") })
    }

    @Test
    fun jsonLimitsEnforced() {
        val deep = "[".repeat(100) + "]".repeat(100)
        assertTrue(errors(deep)[0].contains("Nesting"))
        assertTrue(errors("{\"a\":1,\"a\":2}")[0].contains("Duplicate"))
        assertTrue(errors("{\"schemaVersion\":1} trailing")[0].contains("trailing"))
    }

    @Test
    fun miniJsonParsesEscapes() {
        val v = MiniJson.parse("""{"s":"a\"bA\n","n":-1.5e2,"l":[true,null]}""") as Map<*, *>
        assertEquals("a\"bA\n", v["s"])
        assertEquals(-150.0, v["n"] as Double, 0.0)
        assertEquals(listOf(true, null), v["l"])
    }
}
