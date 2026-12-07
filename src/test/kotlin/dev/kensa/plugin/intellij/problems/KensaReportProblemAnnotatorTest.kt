package dev.kensa.plugin.intellij.problems

import com.intellij.openapi.application.runReadActionBlocking
import com.intellij.openapi.components.service
import com.intellij.testFramework.junit5.TestApplication
import com.intellij.testFramework.junit5.fixture.moduleFixture
import com.intellij.testFramework.junit5.fixture.projectFixture
import com.intellij.testFramework.junit5.fixture.psiFileFixture
import com.intellij.testFramework.junit5.fixture.sourceRootFixture
import dev.kensa.plugin.intellij.gutter.KensaTestResultsService
import dev.kensa.plugin.intellij.settings.KensaSettings
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

@TestApplication
class KensaReportProblemAnnotatorTest {

    private val projectFixture = projectFixture()
    private val moduleFixture = projectFixture.moduleFixture()
    private val sourceRootFixture = moduleFixture.sourceRootFixture()
    private val fileFixture = sourceRootFixture.psiFileFixture(
        "OrderTest.java",
        """
        package com.example;

        class OrderTest {
            void placeOrder() {
                given(anOrder());
                for (int i = 0; i < 3; i++) { }
            }

            static class Nested {
                void inner() {
                    then(it());
                }
            }
        }
        """.trimIndent(),
    )

    @AfterEach
    fun restoreSetting() {
        projectFixture.get().service<KensaSettings>().state.highlightReportErrors = true
    }

    private fun givenProblems(vararg problems: ReportProblem) =
        projectFixture.get().service<KensaTestResultsService>().updateProblems("com.example.OrderTest", null, problems.toList())

    private fun markedText(): List<String> {
        val file = fileFixture.get()
        return runReadActionBlocking {
            KensaReportProblemAnnotator().collectInformation(file).orEmpty().map { it.range.substring(file.text) }
        }
    }

    @Test
    fun `marks the reported statement from its column`() {
        givenProblems(ReportProblem("com.example.OrderTest", "com.example.OrderTest", "placeOrder", 6, 8, "Could not parse: for (...)"))

        assertEquals(listOf("for (int i = 0; i < 3; i++) { }"), markedText())
    }

    @Test
    fun `marks a statement in a nested class`() {
        givenProblems(ReportProblem("com.example.OrderTest${'$'}Nested", "com.example.OrderTest.Nested", "inner", 11, null, "Could not parse: then"))

        assertEquals(listOf("then(it());"), markedText())
    }

    @Test
    fun `marks the method name when the problem has no line`() {
        givenProblems(ReportProblem("com.example.OrderTest", "com.example.OrderTest", "placeOrder", null, null, "Render error (X): y"))

        assertEquals(listOf("placeOrder"), markedText())
    }

    @Test
    fun `marks nothing when highlighting is switched off`() {
        givenProblems(ReportProblem("com.example.OrderTest", "com.example.OrderTest", "placeOrder", 6, 8, "Could not parse: for (...)"))
        projectFixture.get().service<KensaSettings>().state.highlightReportErrors = false

        val file = fileFixture.get()
        assertNull(runReadActionBlocking { KensaReportProblemAnnotator().collectInformation(file) })
    }
}
