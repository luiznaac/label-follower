package com.rafaelfo.labelfollower.integrations.soundeo

data class SoundeoLoginForm(
    val action: String?,
    val hiddenFields: Map<String, String>,
)

object SoundeoLoginFormParser {

    private const val PASSWORD_TYPE = "password"
    private const val HIDDEN_TYPE = "hidden"
    private val FORM = Regex("(?is)<form\\b([^>]*)>(.*?)</form>")
    private val INPUT = Regex("(?is)<input\\b([^>]*)>")
    private val ACTION_ATTRIBUTE = Regex("(?is)\\baction\\s*=\\s*[\"']([^\"']*)[\"']")
    private val TYPE_ATTRIBUTE = Regex("(?is)\\btype\\s*=\\s*[\"']([^\"']*)[\"']")
    private val NAME_ATTRIBUTE = Regex("(?is)\\bname\\s*=\\s*[\"']([^\"']*)[\"']")
    private val VALUE_ATTRIBUTE = Regex("(?is)\\bvalue\\s*=\\s*[\"']([^\"']*)[\"']")

    fun parse(html: String): SoundeoLoginForm? {
        val form = FORM.findAll(html).firstOrNull { match ->
            INPUT.findAll(match.groupValues[2]).any { input ->
                input.attribute(TYPE_ATTRIBUTE)?.equals(PASSWORD_TYPE, ignoreCase = true) == true
            }
        } ?: return null
        val hiddenFields = INPUT.findAll(form.groupValues[2])
            .filter { input -> input.attribute(TYPE_ATTRIBUTE)?.equals(HIDDEN_TYPE, ignoreCase = true) == true }
            .mapNotNull { input ->
                val name = input.attribute(NAME_ATTRIBUTE)?.takeIf(String::isNotBlank)
                    ?: return@mapNotNull null
                name to input.attribute(VALUE_ATTRIBUTE).orEmpty()
            }
            .toMap()
        return SoundeoLoginForm(
            action = form.attribute(ACTION_ATTRIBUTE)?.takeIf(String::isNotBlank),
            hiddenFields = hiddenFields,
        )
    }

    private fun MatchResult.attribute(pattern: Regex): String? =
        pattern.find(groupValues[1])?.groupValues?.get(1)
}
