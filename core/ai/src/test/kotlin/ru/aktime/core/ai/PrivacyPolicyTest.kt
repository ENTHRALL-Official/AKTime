package ru.aktime.core.ai

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import org.junit.Assert.*
import org.junit.Test
import ru.aktime.core.navigation.Registry
import ru.aktime.core.preferences.Opt
import ru.aktime.core.preferences.Profile

class PrivacyPolicyTest {
    private val registry = Registry(listOf(FakeModule("budget"), FakeModule("materials"), FakeModule("career"), FakeModule("thesis")))

    @Test fun sensitiveCategoriesBlockedByDefault() {
        val p = Profile()
        assertTrue(AiPrivacyPolicy.checkRead(p, registry, "budget", SensitiveCategory.BUDGET) is AccessDecision.Redacted)
        assertTrue(AiPrivacyPolicy.checkRead(p, registry, "materials", SensitiveCategory.MATERIALS_TEXT) is AccessDecision.Redacted)
        assertTrue(AiPrivacyPolicy.checkRead(p, registry, "career", SensitiveCategory.CAREER) is AccessDecision.Redacted)
        assertTrue(AiPrivacyPolicy.checkRead(p, registry, "thesis", SensitiveCategory.PERSONAL_RECORDS) is AccessDecision.Redacted)
    }

    @Test fun globalPrivacyOverridesCategoryAllowFlag() {
        val p = Profile(preferencesOf(
            booleanPreferencesKey(AiOptions.allowBudget.id) to true,
            booleanPreferencesKey(Opt.privacy.id) to true
        ))
        val decision = AiPrivacyPolicy.checkRead(p, registry, "budget", SensitiveCategory.BUDGET)
        assertTrue(decision is AccessDecision.Redacted)
        assertEquals(Opt.privacy.id, (decision as AccessDecision.Redacted).unlockSetting)
    }

    @Test fun moduleSensitiveBlocksUnlessOverridden() {
        val p = Profile(preferencesOf(
            booleanPreferencesKey(AiOptions.allowBudget.id) to true,
            booleanPreferencesKey("budget.private") to true
        ))
        assertTrue(AiPrivacyPolicy.checkRead(p, registry, "budget", SensitiveCategory.BUDGET) is AccessDecision.Redacted)
        val overridden = Profile(preferencesOf(
            booleanPreferencesKey(AiOptions.allowBudget.id) to true,
            booleanPreferencesKey("budget.private") to true,
            booleanPreferencesKey(AiOptions.overrideModulePrivate.id) to true
        ))
        assertEquals(AccessDecision.Allowed, AiPrivacyPolicy.checkRead(overridden, registry, "budget", SensitiveCategory.BUDGET))
    }
}
