package io.writeopia.api.core.auth.utils

/**
 * Who may sign up and sign in. Open in production. In staging (`WRITEOPIA_STAGING_MODE=true`)
 * only the listed emails and domains get an account or a token, so a public staging can't be
 * used by anyone who finds it: every path that creates an account or issues tokens asks [allows]
 * (email sign-up, password and Google login, token refresh, legacy email confirmation).
 *
 * The list comes from `WRITEOPIA_ALLOWED_EMAILS`, comma separated: a full address
 * (`ana@gmail.com`) or a whole domain with a leading `@` (`@writeopia.io`, which does not match
 * its subdomains). Unset or empty in staging, [DEFAULT_STAGING] applies: staging never falls open.
 */
class AccountAllowlist private constructor(private val entries: Set<String>?) {

    val isOpen: Boolean get() = entries == null

    /** True when [email] may sign up and sign in; always true when the allowlist is open. */
    fun allows(email: String): Boolean {
        val rules = entries ?: return true
        val normalized = email.trim().lowercase()
        if (normalized.count { it == '@' } != 1 || normalized.startsWith('@')) return false
        return rules.any { rule ->
            if (rule.startsWith("@")) normalized.endsWith(rule) else normalized == rule
        }
    }

    override fun toString(): String = entries?.joinToString(prefix = "only ") ?: "open"

    companion object {
        const val NOT_ALLOWED_MESSAGE = "This environment is restricted to invited accounts"

        val DEFAULT_STAGING: List<String> = listOf("@writeopia.io", "@writeopia.com.br")

        val OPEN = AccountAllowlist(null)

        fun of(entries: Collection<String>): AccountAllowlist = AccountAllowlist(parse(entries).toSet())

        fun fromEnv(
            stagingMode: Boolean,
            raw: String? = System.getenv("WRITEOPIA_ALLOWED_EMAILS"),
        ): AccountAllowlist {
            if (!stagingMode) return OPEN
            val entries = parse(raw?.split(',').orEmpty())
            return AccountAllowlist(entries.ifEmpty { DEFAULT_STAGING }.toSet())
        }

        private fun parse(entries: Collection<String>): List<String> =
            entries.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    }
}
