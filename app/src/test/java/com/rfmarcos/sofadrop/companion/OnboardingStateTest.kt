package com.rfmarcos.sofadrop.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingStateTest {

    private val allModes = DeviceMode.values().toList()

    @Test
    fun shouldShowOnboardingOnlyWhenNotDoneAndNotConfigured() {
        assertTrue(
            OnboardingState.shouldShowOnboarding(
                onboardingDone = false,
                mode = DeviceMode.GOOGLE_TV,
                alreadyConfigured = false,
            ),
        )
        assertFalse(
            OnboardingState.shouldShowOnboarding(
                onboardingDone = true,
                mode = DeviceMode.GOOGLE_TV,
                alreadyConfigured = false,
            ),
        )
        assertFalse(
            OnboardingState.shouldShowOnboarding(
                onboardingDone = false,
                mode = DeviceMode.GOOGLE_TV,
                alreadyConfigured = true,
            ),
        )
        assertFalse(
            OnboardingState.shouldShowOnboarding(
                onboardingDone = true,
                mode = DeviceMode.GOOGLE_TV,
                alreadyConfigured = true,
            ),
        )
    }

    @Test
    fun nextStepWalksFullFlowForEveryDeviceMode() {
        allModes.forEach { mode ->
            assertEquals(OnboardingStep.CHOOSE_FEATURES, OnboardingState.nextStep(OnboardingStep.WELCOME, mode))
            assertEquals(OnboardingStep.CONNECT, OnboardingState.nextStep(OnboardingStep.CHOOSE_FEATURES, mode))
            assertEquals(OnboardingStep.APPLYING, OnboardingState.nextStep(OnboardingStep.CONNECT, mode))
            assertEquals(OnboardingStep.DONE, OnboardingState.nextStep(OnboardingStep.APPLYING, mode))
            assertEquals(OnboardingStep.DONE, OnboardingState.nextStep(OnboardingStep.DONE, mode))
            assertEquals(OnboardingStep.CONNECT, OnboardingState.nextStep(OnboardingStep.CANCELLED, mode))
        }
    }

    @Test
    fun previousStepRewindsAndStopsAtTerminalSteps() {
        assertNull(OnboardingState.previousStep(OnboardingStep.WELCOME))
        assertEquals(OnboardingStep.WELCOME, OnboardingState.previousStep(OnboardingStep.CHOOSE_FEATURES))
        assertEquals(OnboardingStep.CHOOSE_FEATURES, OnboardingState.previousStep(OnboardingStep.CONNECT))
        assertEquals(OnboardingStep.CHOOSE_FEATURES, OnboardingState.previousStep(OnboardingStep.CANCELLED))
        assertNull(OnboardingState.previousStep(OnboardingStep.APPLYING))
        assertNull(OnboardingState.previousStep(OnboardingStep.DONE))
    }

    @Test
    fun stepperIndexMapsStepsToThreeSteps() {
        assertEquals(-1, OnboardingState.stepperIndex(OnboardingStep.WELCOME))
        assertEquals(0, OnboardingState.stepperIndex(OnboardingStep.CHOOSE_FEATURES))
        assertEquals(1, OnboardingState.stepperIndex(OnboardingStep.CONNECT))
        assertEquals(2, OnboardingState.stepperIndex(OnboardingStep.APPLYING))
        assertEquals(2, OnboardingState.stepperIndex(OnboardingStep.DONE))
        assertEquals(2, OnboardingState.stepperIndex(OnboardingStep.CANCELLED))
    }

    @Test
    fun everyDeviceModeFollowsTheSameOrderedFlow() {
        assertEquals(
            setOf(
                DeviceMode.FIRE_OS_8,
                DeviceMode.FIRE_OS_7,
                DeviceMode.GOOGLE_TV,
                DeviceMode.ANDROID_TV,
            ),
            allModes.toSet(),
        )
        val expected = listOf(
            OnboardingStep.WELCOME,
            OnboardingStep.CHOOSE_FEATURES,
            OnboardingStep.CONNECT,
            OnboardingStep.APPLYING,
            OnboardingStep.DONE,
        )
        allModes.forEach { mode ->
            var step = OnboardingStep.WELCOME
            val visited = mutableListOf(step)
            repeat(expected.lastIndex) {
                step = OnboardingState.nextStep(step, mode)
                visited += step
            }
            assertEquals(expected, visited)
            assertTrue(
                OnboardingState.shouldShowOnboarding(
                    onboardingDone = false,
                    mode = mode,
                    alreadyConfigured = false,
                ),
            )
        }
        assertTrue(DeviceMode.FIRE_OS_8.isFireTv)
        assertTrue(DeviceMode.FIRE_OS_7.isFireTv)
        assertFalse(DeviceMode.GOOGLE_TV.isFireTv)
        assertFalse(DeviceMode.ANDROID_TV.isFireTv)
    }

    @Test
    fun onboardingChoicesDefaultsAndStepItemsWork() {
        val defaults = OnboardingChoices()
        assertTrue(defaults.setScreensaver)
        assertTrue(defaults.autoRestore)
        assertFalse(defaults.remoteShortcuts)

        val custom = OnboardingChoices(setScreensaver = false, autoRestore = false, remoteShortcuts = true)
        assertFalse(custom.setScreensaver)
        assertFalse(custom.autoRestore)
        assertTrue(custom.remoteShortcuts)

        val item = StepItem(id = "secure", label = "Secure settings", status = ItemStatus.WORKING)
        assertEquals("secure", item.id)
        assertEquals("Secure settings", item.label)
        assertEquals(ItemStatus.WORKING, item.status)
        assertEquals(
            listOf(ItemStatus.PENDING, ItemStatus.WORKING, ItemStatus.ALLOWED, ItemStatus.WARNING, ItemStatus.FAILED),
            ItemStatus.values().toList(),
        )
    }
}
