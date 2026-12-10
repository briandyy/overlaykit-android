package dev.overlaykit.core

// ---------------------------------------------------------------------------------------------
// Minimal, bounded JSON reader for untrusted imports (no reflection, no code, size/depth limits)
// ---------------------------------------------------------------------------------------------

class JsonLimitException(message: String) : Exception(message)

object MiniJson {
    data class Limits(val maxChars: Int = 256_000, val maxDepth: Int = 24, val maxEntries: Int = 5_000)

    /** Returns Map<String, Any?>, List<Any?>, String, Double, Boolean or null. */
    fun parse(text: String, limits: Limits = Limits()): Any? {
        if (text.length > limits.maxChars) throw JsonLimitException("Document larger than ${limits.maxChars} characters")
        val p = Parser(text, limits)
        p.ws()
        val v = p.value(0)
        p.ws()
        if (p.i != text.length) p.fail("Unexpected trailing content")
        return v
    }

    private class Parser(val s: String, val limits: Limits) {
        var i = 0
        var entries = 0

        fun fail(msg: String): Nothing = throw JsonLimitException("$msg at offset $i")

        fun ws() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
        }

        fun value(depth: Int): Any? {
            if (depth > limits.maxDepth) fail("Nesting deeper than ${limits.maxDepth}")
            if (i >= s.length) fail("Unexpected end")
            return when (val ch = s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (ch == '-' || ch in '0'..'9') num() else fail("Unexpected '$ch'")
            }
        }

        fun count() {
            if (++entries > limits.maxEntries) fail("More than ${limits.maxEntries} entries")
        }

        fun obj(depth: Int): Map<String, Any?> {
            i++
            val m = LinkedHashMap<String, Any?>()
            ws()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                ws()
                if (i >= s.length || s[i] != '"') fail("Expected key")
                val k = str()
                if (m.containsKey(k)) fail("Duplicate key '$k'")
                ws()
                if (i >= s.length || s[i] != ':') fail("Expected ':'")
                i++
                ws()
                m[k] = value(depth + 1)
                count()
                ws()
                if (i >= s.length) fail("Unexpected end")
                when (s[i]) {
                    ',' -> i++
                    '}' -> { i++; return m }
                    else -> fail("Expected ',' or '}'")
                }
            }
        }

        fun arr(depth: Int): List<Any?> {
            i++
            val l = ArrayList<Any?>()
            ws()
            if (i < s.length && s[i] == ']') { i++; return l }
            while (true) {
                ws()
                l += value(depth + 1)
                count()
                ws()
                if (i >= s.length) fail("Unexpected end")
                when (s[i]) {
                    ',' -> i++
                    ']' -> { i++; return l }
                    else -> fail("Expected ',' or ']'")
                }
            }
        }

        fun str(): String {
            i++
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) fail("Unterminated string")
                val ch = s[i++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> {
                        if (i >= s.length) fail("Bad escape")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) fail("Bad unicode escape")
                                val hex = s.substring(i, i + 4)
                                sb.append(hex.toIntOrNull(16)?.toChar() ?: fail("Bad unicode escape"))
                                i += 4
                            }
                            else -> fail("Bad escape")
                        }
                    }
                    ch < ' ' -> fail("Control character in string")
                    else -> sb.append(ch)
                }
                if (sb.length > 10_000) fail("String too long")
            }
        }

        fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) fail("Expected $word")
            i += word.length
            return v
        }

        fun num(): Double {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            val d = s.substring(start, i).toDoubleOrNull() ?: fail("Bad number")
            if (!d.isFinite()) fail("Number out of range")
            return d
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Declarative schema (versioned, validated before rendering; never contains executable code)
// ---------------------------------------------------------------------------------------------

data class SchemaCategory(val id: String, val labelKey: String)
data class SchemaOption(val id: String, val labelKey: String)

data class FeatureDescriptor(
    val id: String,
    val labelKey: String,
    val descriptionKey: String?,
    val category: String,
    val component: String,
    val valueType: ValueType,
    val default: Any,
    val numeric: NumericSpec?,
    val options: List<SchemaOption>,
    val commitPolicy: CommitPolicy,
    val requires: List<String>,
    val quickAccess: Boolean,
    val pinnable: Boolean,
    val binding: BindingKind,
)

data class SchemaDocument(
    val schemaVersion: Int,
    val categories: List<SchemaCategory>,
    val features: List<FeatureDescriptor>,
    val warnings: List<String>,
)

sealed interface SchemaResult {
    data class Ok(val document: SchemaDocument) : SchemaResult
    data class Error(val errors: List<String>) : SchemaResult
}

object SchemaParser {
    const val SUPPORTED_MAJOR = 1
    const val MAX_FEATURES = 1000
    private val ID_RE = Regex("^[A-Za-z0-9_.-]{1,64}$")

    /** Component type → value type it requires. Extended by the registry at runtime. */
    val DEFAULT_COMPONENTS: Map<String, ValueType> = mapOf(
        "toggle" to ValueType.BOOLEAN,
        "checkbox" to ValueType.BOOLEAN,
        "slider" to ValueType.NUMBER,
        "stepper" to ValueType.NUMBER,
        "number" to ValueType.NUMBER,
        "dropdown" to ValueType.OPTION_ID,
        "segmented" to ValueType.OPTION_ID,
        "multiselect" to ValueType.OPTION_IDS,
        "text" to ValueType.TEXT,
        "color" to ValueType.COLOR,
    )

    private val KNOWN_ROOT = setOf("schemaVersion", "categories", "features")
    private val KNOWN_FEATURE = setOf(
        "id", "labelKey", "descriptionKey", "category", "component", "valueType", "default", "constraints",
        "options", "commitPolicy", "requires", "quickAccess", "pinnable", "binding",
    )

    fun parse(text: String, components: Map<String, ValueType> = DEFAULT_COMPONENTS): SchemaResult {
        val root = try {
            MiniJson.parse(text)
        } catch (e: JsonLimitException) {
            return SchemaResult.Error(listOf("Invalid JSON: ${e.message}"))
        }
        val errors = ArrayList<String>()
        val warnings = ArrayList<String>()
        if (root !is Map<*, *>) return SchemaResult.Error(listOf("Root must be an object"))

        val version = (root["schemaVersion"] as? Double)?.toInt()
        if (version == null) return SchemaResult.Error(listOf("Missing schemaVersion"))
        if (version != SUPPORTED_MAJOR) {
            return SchemaResult.Error(listOf("Incompatible schemaVersion $version (supported: $SUPPORTED_MAJOR)"))
        }
        root.keys.filter { it !in KNOWN_ROOT }.forEach { warnings += "Ignored unknown root field '$it'" }

        val categories = ArrayList<SchemaCategory>()
        (root["categories"] as? List<*>)?.forEachIndexed { idx, raw ->
            val m = raw as? Map<*, *>
            val id = m?.get("id") as? String
            if (m == null || id == null || !ID_RE.matches(id)) {
                errors += "categories[$idx]: invalid id"
            } else if (categories.any { it.id == id }) {
                errors += "categories[$idx]: duplicate id '$id'"
            } else {
                categories += SchemaCategory(id, (m["labelKey"] as? String) ?: id)
            }
        } ?: errors.add("Missing categories array")

        val rawFeatures = root["features"] as? List<*>
        if (rawFeatures == null) errors += "Missing features array"
        if (rawFeatures != null && rawFeatures.size > MAX_FEATURES) errors += "More than $MAX_FEATURES features"

        val features = ArrayList<FeatureDescriptor>()
        val ids = HashSet<String>()
        rawFeatures?.take(MAX_FEATURES)?.forEachIndexed { idx, raw ->
            val where = "features[$idx]"
            val m = raw as? Map<*, *>
            if (m == null) { errors += "$where: must be an object"; return@forEachIndexed }
            val id = m["id"] as? String
            if (id == null || !ID_RE.matches(id)) { errors += "$where: invalid id"; return@forEachIndexed }
            if (!ids.add(id)) { errors += "$where: duplicate id '$id'"; return@forEachIndexed }
            m.keys.filter { it !in KNOWN_FEATURE }.forEach { warnings += "$id: ignored unknown field '$it'" }

            val component = m["component"] as? String
            val expected = component?.let { components[it] }
            if (expected == null) { errors += "$id: unsupported component '$component'"; return@forEachIndexed }
            val vt = (m["valueType"] as? String)?.let { ValueType.fromSchema(it) }
            if (vt == null) { errors += "$id: invalid valueType '${m["valueType"]}'"; return@forEachIndexed }
            if (vt != expected) { errors += "$id: component '$component' requires valueType '${expected.schemaName}'"; return@forEachIndexed }

            val category = m["category"] as? String
            if (category == null || categories.none { it.id == category }) errors += "$id: unknown category '$category'"

            var numeric: NumericSpec? = null
            if (vt == ValueType.NUMBER) {
                val cons = m["constraints"] as? Map<*, *>
                val min = cons?.get("min") as? Double
                val max = cons?.get("max") as? Double
                val step = (cons?.get("step") as? Double) ?: 0.0
                if (min == null || max == null) {
                    errors += "$id: number needs constraints.min and constraints.max"
                } else {
                    numeric = runCatching {
                        NumericSpec(min, max, step, unit = cons["unit"] as? String)
                    }.getOrElse { errors += "$id: ${it.message}"; null }
                }
            }

            val options = ArrayList<SchemaOption>()
            if (vt == ValueType.OPTION_ID || vt == ValueType.OPTION_IDS) {
                val raws = m["options"] as? List<*>
                if (raws == null || raws.isEmpty()) errors += "$id: options required"
                raws?.forEach { o ->
                    val om = o as? Map<*, *>
                    val oid = om?.get("id") as? String
                    if (oid == null || !ID_RE.matches(oid)) errors += "$id: option with invalid id"
                    else if (options.any { it.id == oid }) errors += "$id: duplicate option '$oid'"
                    else options += SchemaOption(oid, (om["labelKey"] as? String) ?: oid)
                }
            }

            val default: Any? = when (vt) {
                ValueType.BOOLEAN -> m["default"] as? Boolean
                ValueType.NUMBER -> (m["default"] as? Double)?.let { d ->
                    numeric?.validate(d)?.let { err -> errors += "$id: default $err"; null } ?: d
                }
                ValueType.OPTION_ID -> (m["default"] as? String)?.takeIf { d -> options.any { it.id == d } }
                ValueType.OPTION_IDS -> (m["default"] as? List<*>)?.filterIsInstance<String>()?.toSet()
                    ?.takeIf { set -> set.all { d -> options.any { it.id == d } } }
                ValueType.TEXT -> m["default"] as? String
                ValueType.COLOR -> (m["default"] as? String)?.let { ColorMath.parseHex(it) }
            }
            if (default == null) { errors += "$id: missing or invalid default"; return@forEachIndexed }

            val policy = when (val p = m["commitPolicy"] as? String) {
                null, "immediate" -> CommitPolicy.IMMEDIATE
                "onRelease" -> CommitPolicy.ON_RELEASE
                "explicit" -> CommitPolicy.EXPLICIT
                else -> { errors += "$id: unknown commitPolicy '$p'"; CommitPolicy.IMMEDIATE }
            }
            val binding = when (val b = m["binding"] as? String) {
                null, "engine" -> BindingKind.ENGINE
                "local" -> BindingKind.LOCAL
                else -> { errors += "$id: unknown binding '$b'"; BindingKind.ENGINE }
            }
            val requires = (m["requires"] as? List<*>)?.map { it as? String ?: "" } ?: emptyList()

            features += FeatureDescriptor(
                id = id, labelKey = (m["labelKey"] as? String) ?: id, descriptionKey = m["descriptionKey"] as? String,
                category = category ?: "", component = component!!, valueType = vt, default = default,
                numeric = numeric, options = options, commitPolicy = policy, requires = requires,
                quickAccess = m["quickAccess"] == true, pinnable = m["pinnable"] == true, binding = binding,
            )
        }

        // Dependency references must exist and point at boolean features; no cycles.
        val byId = features.associateBy { it.id }
        for (f in features) for (r in f.requires) {
            val target = byId[r]
            if (target == null) errors += "${f.id}: requires unknown feature '$r'"
            else if (target.valueType != ValueType.BOOLEAN) errors += "${f.id}: requires non-boolean feature '$r'"
        }
        findCycle(features)?.let { errors += "Dependency cycle: ${it.joinToString(" → ")}" }

        return if (errors.isEmpty()) SchemaResult.Ok(SchemaDocument(version, categories, features, warnings))
        else SchemaResult.Error(errors)
    }

    fun findCycle(features: List<FeatureDescriptor>): List<String>? {
        val graph = features.associate { it.id to it.requires }
        val state = HashMap<String, Int>() // 1 = visiting, 2 = done
        val stack = ArrayList<String>()
        fun visit(n: String): List<String>? {
            when (state[n]) {
                1 -> return stack.subList(stack.indexOf(n), stack.size) + n
                2 -> return null
            }
            state[n] = 1
            stack += n
            for (m in graph[n].orEmpty()) if (graph.containsKey(m)) visit(m)?.let { return it }
            stack.removeAt(stack.size - 1)
            state[n] = 2
            return null
        }
        for (f in features) visit(f.id)?.let { return it }
        return null
    }
}
