package ru.aktime.core.ai

import ru.aktime.core.navigation.ModuleFeature
import ru.aktime.core.navigation.Registry
import ru.aktime.core.preferences.Flag
import ru.aktime.core.preferences.NumberOption
import ru.aktime.core.preferences.Opt
import ru.aktime.core.preferences.Option
import ru.aktime.core.preferences.Profile

object AiOptions {
    val maxSteps = NumberOption("ai.maxSteps", "Лимит шагов агента", 10, listOf(4, 6, 8, 10, 15, 20))
    val allowBudget = Flag("ai.allowBudget", "Разрешить ИИ читать суммы бюджета", false)
    val allowMaterialsText = Flag("ai.allowMaterialsText", "Разрешить ИИ читать текст конспектов", false)
    val allowCareer = Flag("ai.allowCareer", "Разрешить ИИ читать портфолио и вакансии", false)
    val allowPersonalRecords = Flag(
        "ai.allowPersonalRecords",
        "Разрешить ИИ читать личные тексты (диплом, дневник, история обращений, чтение)",
        false
    )
    val overrideModulePrivate = Flag(
        "ai.overrideModulePrivate",
        "Читать модули с включённым «Скрывать подробности»",
        false
    )
    val consentAccepted = Flag("ai.consentAccepted", "Согласие на отправку запросов API-провайдеру", false)

    val privacyFlags: List<Option<*>> = listOf(
        allowBudget,
        allowMaterialsText,
        allowCareer,
        allowPersonalRecords,
        overrideModulePrivate
    )

    val all: List<Option<*>> = listOf(maxSteps) + privacyFlags + listOf(consentAccepted)
}

enum class SensitiveCategory(val unlockOption: Flag?, val label: String) {
    NONE(null, ""),
    BUDGET(AiOptions.allowBudget, "суммы и операции бюджета"),
    MATERIALS_TEXT(AiOptions.allowMaterialsText, "текст материалов и конспектов"),
    CAREER(AiOptions.allowCareer, "портфолио, резюме и вакансии"),
    PERSONAL_RECORDS(AiOptions.allowPersonalRecords, "личные тексты и историю обращений")
}

sealed interface AccessDecision {
    data object Allowed : AccessDecision
    data class Redacted(val reason: String, val unlockSetting: String) : AccessDecision
}

object AiPrivacyPolicy {
    fun checkRead(
        profile: Profile,
        registry: Registry,
        moduleId: String? = null,
        category: SensitiveCategory = SensitiveCategory.NONE
    ): AccessDecision {
        if (profile[Opt.privacy] && category != SensitiveCategory.NONE) {
            return AccessDecision.Redacted(
                reason = "Включён глобальный режим приватности («Скрывать личные данные»)",
                unlockSetting = Opt.privacy.id
            )
        }
        if (moduleId != null && !profile[AiOptions.overrideModulePrivate]) {
            val module = registry.modules.firstOrNull { it.id == moduleId }
            if (module is ModuleFeature && profile[module.sensitive]) {
                return AccessDecision.Redacted(
                    reason = "Для модуля «${module.title}» включено «Скрывать подробности»",
                    unlockSetting = "${module.id}.private"
                )
            }
        }
        val flag = category.unlockOption
        if (flag != null && !profile[flag]) {
            return AccessDecision.Redacted(
                reason = "Доступ к разделу «${category.label}» отключён в настройках приватности модуля «ИИ»",
                unlockSetting = flag.id
            )
        }
        return AccessDecision.Allowed
    }
}
