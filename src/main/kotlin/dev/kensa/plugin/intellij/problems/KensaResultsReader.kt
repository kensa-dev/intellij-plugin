package dev.kensa.plugin.intellij.problems

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import java.io.File

/**
 * A parse or render error Kensa recorded against a test method. [testClassFqn] is the class the
 * report lists the test under, as Kensa writes it. [sourceClassFqn] names the class whose source
 * file [line] refers to: the method's declaring class for an inherited test, else the test class.
 * [line] is 1-based and [column] 0-based; either may be missing.
 */
data class ReportProblem(
    val testClassFqn: String,
    val sourceClassFqn: String,
    val methodName: String,
    val line: Int?,
    val column: Int?,
    val message: String,
)

object KensaResultsReader {

    private val gson = Gson()

    /** The problems in a bundle's `results/<testClass>.json`, or none when the file is missing or unreadable. */
    fun problemsFor(bundleDir: File, testClassFqn: String): List<ReportProblem> {
        val file = File(File(bundleDir, "results"), "$testClassFqn.json")
        if (!file.isFile) return emptyList()
        return runCatching { problemsIn(file.readText()) }.getOrDefault(emptyList())
    }

    private fun problemsIn(resultsJson: String): List<ReportProblem> {
        val root = gson.fromJson(resultsJson, KensaResultsRoot::class.java) ?: return emptyList()
        val testClass = root.testClass ?: return emptyList()
        return root.tests.orEmpty().flatMap { problemsOf(it, testClass) }.distinct()
    }

    private fun problemsOf(test: KensaResultsTest, testClass: String): List<ReportProblem> {
        val method = test.testMethod ?: return emptyList()
        val sourceClass = sourceName(test.declaringClass ?: testClass)
        val parse = test.parseErrors.orEmpty().mapNotNull { e ->
            e.message?.let { ReportProblem(testClass, sourceClass, method, e.line, e.column, it) }
        }
        val render = test.invocations.orEmpty()
            .flatMap { it.renderErrors.orEmpty() }
            .mapNotNull { e ->
                e.message?.let {
                    val message = e.type?.let { type -> "Render error ($type): $it" } ?: "Render error: $it"
                    ReportProblem(testClass, sourceClass, method, e.line, null, message)
                }
            }
        return parse + render
    }

    // Kensa writes JVM binary names; PSI qualified names use '.' for nested classes.
    private fun sourceName(binaryName: String) = binaryName.replace('$', '.')
}

private data class KensaResultsRoot(
    @SerializedName("testClass") val testClass: String?,
    @SerializedName("tests") val tests: List<KensaResultsTest>?,
)

private data class KensaResultsTest(
    @SerializedName("testMethod") val testMethod: String?,
    @SerializedName("declaringClass") val declaringClass: String?,
    @SerializedName("parseErrors") val parseErrors: List<KensaParseError>?,
    @SerializedName("invocations") val invocations: List<KensaInvocation>?,
)

private data class KensaParseError(
    @SerializedName("line") val line: Int?,
    @SerializedName("column") val column: Int?,
    @SerializedName("message") val message: String?,
)

private data class KensaInvocation(
    @SerializedName("renderErrors") val renderErrors: List<KensaRenderError>?,
)

private data class KensaRenderError(
    @SerializedName("type") val type: String?,
    @SerializedName("message") val message: String?,
    @SerializedName("line") val line: Int?,
)
