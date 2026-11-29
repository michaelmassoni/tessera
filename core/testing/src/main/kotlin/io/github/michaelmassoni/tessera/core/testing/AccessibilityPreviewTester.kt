package io.github.michaelmassoni.tessera.core.testing

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import com.github.takahirom.roborazzi.AndroidComposePreviewTester
import com.github.takahirom.roborazzi.ComposePreviewTester
import com.github.takahirom.roborazzi.ComposePreviewTester.TestParameter.JUnit4TestParameter.AndroidPreviewJUnit4TestParameter
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.checkRoboAccessibility
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityViewCheckResult
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityViewCheckException
import com.google.android.apps.common.testing.accessibility.framework.uielement.ViewHierarchyElement
import org.hamcrest.BaseMatcher
import org.hamcrest.Description
import java.io.File

/**
 * Roborazzi's preview tester, plus Google's Accessibility Test Framework on every preview: after
 * the screenshot, the screen is checked for touch targets under 48 dp, missing labels, low
 * contrast and the like. Findings don't fail the build (yet): each preview's go to
 * `build/reports/accessibility/<preview>.txt`, the list the accessibility pass works from
 * (CLAUDE.md, Build and quality). A preview with none leaves no file.
 */
@OptIn(ExperimentalRoborazziApi::class, ExperimentalTestApi::class)
class AccessibilityPreviewTester : ComposePreviewTester<AndroidPreviewJUnit4TestParameter> {
    private val screenshots = AndroidComposePreviewTester()

    override fun options(): ComposePreviewTester.Options = screenshots.options()

    override fun testParameters(): List<AndroidPreviewJUnit4TestParameter> = screenshots.testParameters()

    override fun test(testParameter: AndroidPreviewJUnit4TestParameter) {
        // The screenshot first: a ComposeUiTest started before it would stop its test rule working.
        screenshots.test(testParameter)
        val name =
            testParameter.preview
                .toString()
                .replace(Regex("[^A-Za-z0-9._-]+"), "_")
                .take(MAX_NAME)
        val report = File(System.getProperty("user.dir"), "build/reports/accessibility/$name.txt")
        report.delete()
        val findings = mutableListOf<String>()
        try {
            // Drawn in a test of its own: the screenshot tester draws the preview its own way.
            runComposeUiTest {
                setContent { testParameter.preview() }
                // Each window: the screen, and any dialog or menu open over it.
                val roots = onAllNodes(isRoot())
                for (i in roots.fetchSemanticsNodes().indices) {
                    try {
                        roots[i].checkRoboAccessibility(
                            RoborazziATFAccessibilityCheckOptions(
                                checker = RoborazziATFAccessibilityChecker(AccessibilityCheckPreset.LATEST, NotTextContrastProblems),
                                failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
                            ),
                        )
                    } catch (e: AccessibilityViewCheckException) {
                        findings += e.message.orEmpty()
                    }
                }
            }
        } catch (e: IllegalStateException) {
            // A preview that can't be drawn a second time in this test.
            System.err.println("Accessibility check skipped for $name: ${e.message}")
        }
        if (findings.isNotEmpty()) {
            report.parentFile?.mkdirs()
            report.writeText(findings.joinToString("\n\n"))
        }
    }

    private companion object {
        const val MAX_NAME = 180
    }
}

/**
 * Text contrast findings that aren't contrast problems (docs/decisions.md, 2026-11-29):
 * - Text in a disabled control. WCAG 1.4.3 exempts inactive components, and Material draws them
 *   faded on purpose.
 * - Text fields. The framework estimates text colour from the field's pixels, and in an outlined
 *   field the border (Material's `outline`, 3:1 as a control boundary should be) outweighs short
 *   text; the label and text themselves are `onSurfaceVariant` and `onSurface`.
 */
private object NotTextContrastProblems : BaseMatcher<AccessibilityViewCheckResult>() {
    override fun matches(item: Any?): Boolean {
        val result = item as? AccessibilityViewCheckResult ?: return false
        if (result.sourceCheckClass != TextContrastCheck::class.java) return false
        var element: ViewHierarchyElement? = result.element
        while (element != null) {
            if (element.isDisabled || element.isTextField) return true
            element = element.parentView
        }
        return false
    }

    override fun describeTo(description: Description) {
        description.appendText("text contrast in a disabled control or a text field")
    }

    private val ViewHierarchyElement.isDisabled get() = !isEnabled

    private val ViewHierarchyElement.isTextField
        get() = isEditable == true || className?.toString() == "android.widget.EditText"
}
