package dev.kensa.plugin.intellij.problems

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

class KensaResultsReaderTest {

    private val bundle: File = Files.createTempDirectory("kensa-results").toFile()

    private fun problemsFromResults(testClass: String, json: String): List<ReportProblem> {
        File(bundle, "results").apply { mkdirs() }.resolve("$testClass.json").writeText(json)
        return KensaResultsReader.problemsFor(bundle, testClass)
    }

    @Test
    fun `reads a parse error with its line and column`() {
        val problems = problemsFromResults(
            "com.example.OrderTest",
            """
            {"testClass":"com.example.OrderTest","tests":[
              {"testMethod":"placeOrder",
               "parseErrors":[{"line":14,"column":8,"message":"Could not parse: for (...)","detail":"No transition"}]},
              {"testMethod":"cancelOrder","invocations":[{}]}
            ]}
            """.trimIndent()
        )

        assertEquals(
            listOf(ReportProblem("com.example.OrderTest", "com.example.OrderTest", "placeOrder", 14, 8, "Could not parse: for (...)")),
            problems,
        )
    }

    @Test
    fun `reads a render error once however many invocations repeat it`() {
        val problems = problemsFromResults(
            "com.example.OrderTest",
            """
            {"testClass":"com.example.OrderTest","tests":[
              {"testMethod":"placeOrder","invocations":[
                {"renderErrors":[{"type":"ValueResolution","message":"no value","line":12}]},
                {"renderErrors":[{"type":"ValueResolution","message":"no value","line":12}]}
              ]}
            ]}
            """.trimIndent()
        )

        assertEquals(
            listOf(ReportProblem("com.example.OrderTest", "com.example.OrderTest", "placeOrder", 12, null, "Render error (ValueResolution): no value")),
            problems,
        )
    }

    @Test
    fun `an inherited test's problems belong to its declaring class's source but stay under its test class`() {
        val problems = problemsFromResults(
            "com.example.ConcreteTest",
            """
            {"testClass":"com.example.ConcreteTest","tests":[
              {"testMethod":"inherited","declaringClass":"com.example.Outer${'$'}BaseTest",
               "parseErrors":[{"line":3,"message":"Could not parse: x"}]}
            ]}
            """.trimIndent()
        )

        assertEquals(listOf("com.example.ConcreteTest" to "com.example.Outer.BaseTest"), problems.map { it.testClassFqn to it.sourceClassFqn })
    }

    @Test
    fun `reads a pre-1_0_4 parse error that has only line and message`() {
        val problems = problemsFromResults(
            "a.B",
            """{"testClass":"a.B","tests":[{"testMethod":"m","parseErrors":[{"line":-1,"message":"No transition"}]}]}"""
        )

        assertEquals(listOf(ReportProblem("a.B", "a.B", "m", -1, null, "No transition")), problems)
    }

    @Test
    fun `missing or malformed results file yields no problems`() {
        assertEquals(emptyList<ReportProblem>(), KensaResultsReader.problemsFor(bundle, "a.Missing"))
        assertEquals(emptyList<ReportProblem>(), problemsFromResults("a.Broken", "{ not json"))
    }
}
