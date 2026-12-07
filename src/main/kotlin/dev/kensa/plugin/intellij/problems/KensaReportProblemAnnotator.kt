package dev.kensa.plugin.intellij.problems

import com.intellij.icons.AllIcons
import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.ExternalAnnotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.util.text.StringUtil
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import dev.kensa.plugin.intellij.gutter.KensaReportOpener
import dev.kensa.plugin.intellij.gutter.KensaSourceSetResolver
import dev.kensa.plugin.intellij.gutter.KensaTestResultsService
import dev.kensa.plugin.intellij.settings.KensaSettings
import org.jetbrains.uast.UClass
import org.jetbrains.uast.UFile
import org.jetbrains.uast.toUElement
import java.awt.event.MouseEvent
import javax.swing.Icon

/**
 * Marks the statements the last Kensa report could not parse or render. Kensa only learns of these
 * after a run, so the marks come from the loaded report, not from the source being edited: they
 * move with the next run, not with each keystroke.
 */
class KensaReportProblemAnnotator : ExternalAnnotator<List<ProblemMark>, List<ProblemMark>>() {

    // The platform default skips files with syntax errors; the marks come from the last run, not this text, so keep them.
    override fun collectInformation(file: PsiFile, editor: Editor, hasErrors: Boolean): List<ProblemMark>? =
        collectInformation(file)

    override fun collectInformation(file: PsiFile): List<ProblemMark>? {
        val project = file.project
        if (!project.service<KensaSettings>().state.highlightReportErrors) return null
        val uFile = file.toUElement(UFile::class.java) ?: return null
        val document = PsiDocumentManager.getInstance(project).getDocument(file) ?: return null
        val results = project.service<KensaTestResultsService>()
        val fileSourceId = KensaSourceSetResolver.resolve(file)

        return allClasses(uFile.classes)
            .flatMap { uClass -> marksIn(uClass, document, fileSourceId, uClass.qualifiedName?.let { results.problemsForSourceClass(it, fileSourceId) }.orEmpty()) }
            .takeIf { it.isNotEmpty() }
    }

    override fun doAnnotate(collectedInfo: List<ProblemMark>?): List<ProblemMark>? = collectedInfo

    override fun apply(file: PsiFile, annotationResult: List<ProblemMark>?, holder: AnnotationHolder) {
        annotationResult?.forEach { mark ->
            val message = mark.problem.message
            val tooltip = "<html><b>Kensa</b> ${StringUtil.escapeXmlEntities(message)}" +
                "<br/><small>From the last Kensa report. Re-run the test to refresh.</small></html>"
            holder.newAnnotation(HighlightSeverity.WARNING, "Kensa: $message")
                .range(mark.range)
                .tooltip(tooltip)
                .gutterIconRenderer(ProblemGutterIcon(mark, tooltip))
                .create()
        }
    }

    private fun marksIn(uClass: UClass, document: Document, fileSourceId: String?, problems: List<ReportProblem>): List<ProblemMark> {
        if (problems.isEmpty()) return emptyList()
        val methodNameRanges = uClass.methods
            .mapNotNull { m -> m.uastAnchor?.sourcePsi?.textRange?.let { m.name to it } }
            .toMap()
        return problems.mapNotNull { problem ->
            (ProblemRanges.lineRange(document, problem.line, problem.column) ?: methodNameRanges[problem.methodName])
                ?.let { ProblemMark(it, problem, fileSourceId) }
        }
    }

    private fun allClasses(classes: List<UClass>): List<UClass> =
        classes.flatMap { listOf(it) + allClasses(it.innerClasses.toList()) }
}

data class ProblemMark(val range: TextRange, val problem: ReportProblem, val fileSourceId: String?)

/** A warning icon on the marked line; a click opens the test in the local Kensa report. */
private class ProblemGutterIcon(private val mark: ProblemMark, private val tooltip: String) : GutterIconRenderer() {

    override fun getIcon(): Icon = AllIcons.General.BalloonWarning12

    override fun getTooltipText(): String = tooltip

    override fun getClickAction(): AnAction = object : AnAction() {
        override fun actionPerformed(e: AnActionEvent) {
            val project = e.project ?: return
            KensaReportOpener.openLocal(
                e.inputEvent as? MouseEvent, project, mark.problem.testClassFqn, mark.problem.methodName, mark.fileSourceId,
            )
        }
    }

    override fun equals(other: Any?): Boolean = other is ProblemGutterIcon && other.mark == mark

    override fun hashCode(): Int = mark.hashCode()
}

object ProblemRanges {

    /**
     * The span to mark for a problem at 1-based [line] and 0-based [column]: from the column, or the
     * line's first non-blank character, to its last non-blank one. Null when the line is unknown or
     * no longer in the document, so the caller can fall back to the method name.
     */
    fun lineRange(document: Document, line: Int?, column: Int?): TextRange? {
        if (line == null || line < 1 || line > document.lineCount) return null
        val lineStart = document.getLineStartOffset(line - 1)
        val lineEnd = document.getLineEndOffset(line - 1)
        val text = document.charsSequence

        var end = lineEnd
        while (end > lineStart && text[end - 1].isWhitespace()) end--

        var start = column?.takeIf { it >= 0 }?.let { lineStart + it } ?: lineStart
        while (start < end && text[start].isWhitespace()) start++

        return if (start < end) TextRange(start, end) else null
    }
}
