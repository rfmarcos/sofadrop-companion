package com.rfmarcos.sofadrop.companion

enum class OnboardingStep {
    WELCOME,
    CHOOSE_FEATURES,
    CONNECT,
    APPLYING,
    DONE,
    CANCELLED,
}

data class OnboardingChoices(
    val setScreensaver: Boolean = true,
    val autoRestore: Boolean = true,
    val remoteShortcuts: Boolean = false,
)

enum class ItemStatus {
    PENDING,
    WORKING,
    ALLOWED,
    WARNING,
    FAILED,
}

data class StepItem(
    val id: String,
    val label: String,
    val status: ItemStatus,
)

object OnboardingState {
    fun shouldShowOnboarding(
        onboardingDone: Boolean,
        mode: DeviceMode,
        alreadyConfigured: Boolean,
    ): Boolean = !onboardingDone && !alreadyConfigured

    @Suppress("UNUSED_PARAMETER")
    fun nextStep(current: OnboardingStep, mode: DeviceMode): OnboardingStep = when (current) {
        OnboardingStep.WELCOME -> OnboardingStep.CHOOSE_FEATURES
        OnboardingStep.CHOOSE_FEATURES -> OnboardingStep.CONNECT
        OnboardingStep.CONNECT -> OnboardingStep.APPLYING
        OnboardingStep.APPLYING -> OnboardingStep.DONE
        OnboardingStep.DONE -> OnboardingStep.DONE
        OnboardingStep.CANCELLED -> OnboardingStep.CONNECT
    }

    fun previousStep(current: OnboardingStep): OnboardingStep? = when (current) {
        OnboardingStep.WELCOME -> null
        OnboardingStep.CHOOSE_FEATURES -> OnboardingStep.WELCOME
        OnboardingStep.CONNECT -> OnboardingStep.CHOOSE_FEATURES
        OnboardingStep.APPLYING -> null
        OnboardingStep.DONE -> null
        OnboardingStep.CANCELLED -> OnboardingStep.CHOOSE_FEATURES
    }

    fun stepperIndex(step: OnboardingStep): Int = when (step) {
        OnboardingStep.WELCOME -> -1
        OnboardingStep.CHOOSE_FEATURES -> 0
        OnboardingStep.CONNECT -> 1
        OnboardingStep.APPLYING, OnboardingStep.DONE, OnboardingStep.CANCELLED -> 2
    }
}
