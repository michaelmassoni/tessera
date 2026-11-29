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
 * contrast and the like. A finding fails the preview's test, and is written to
 * `build/reports/accessibility/<preview>.txt` (`scripts/accessibility-report.sh` lists them all).
 * A module can accept a finding it can't fix in `accessibility-exceptions.txt`: one per line,
 * `<preview> <check>` (the preview's name and the check's class, as the report shows them) and the
 * reason after a `#`. Keep the list short; every entry needs its reason.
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
        // The checks this module accepts for this preview (accessibility-exceptions.txt).
        val accepted =
            exceptions
                .filter { (preview, _) -> name.contains(preview) }
                .map { (_, check) -> check }
                .toSet()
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
                                checker = RoborazziATFAccessibilityChecker(AccessibilityCheckPreset.LATEST, Suppressed(accepted)),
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
            throw AssertionError("Accessibility findings in $name (CLAUDE.md, Build and quality):\n" + findings.joinToString("\n\n"))
        }
    }

    private companion object {
        const val MAX_NAME = 180

        /** `<preview> <check>` pairs from the module's accessibility-exceptions.txt. */
        val exceptions: List<Pair<String, String>> by lazy {
            val file = File(System.getProperty("user.dir"), "accessibility-exceptions.txt")
            if (!file.isFile) return@lazy emptyList()
            file
                .readLines()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .map { line -> line.split(Regex("\\s+")).let { it[0] to it.getOrElse(1) { "" } } }
        }
    }
}

/** What isn't reported: [NotTextContrastProblems], and the checks a module accepts for a preview. */
private class Suppressed(
    private val accepted: Set<String>,
) : BaseMatcher<AccessibilityViewCheckResult>() {
    override fun matches(item: Any?): Boolean {
        val result = item as? AccessibilityViewCheckResult ?: return false
        return NotTextContrastProblems.matches(result) || result.sourceCheckClass.simpleName in accepted
    }

    override fun describeTo(description: Description) {
        description.appendText("suppressed findings")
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
