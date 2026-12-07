package dev.kensa.plugin.intellij.gutter

import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.testFramework.junit5.TestApplication
import com.intellij.testFramework.junit5.fixture.projectFixture
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

@TestApplication
class KensaIndexLoaderTest {

    private val projectFixture = projectFixture()
    private val reopenedProjectFixture = projectFixture()

    @Test
    fun `scan walks filesystem and loads indices without VFS`() {
        val project = projectFixture.get()
        val root = Files.createTempDirectory("kensa-scan-test").toFile()
        val moduleOutputDir = File(root, "some-module/build/kensa-output").apply { mkdirs() }
        File(moduleOutputDir, "indices.json").writeText(
            """
            {
              "indices": [
                {
                  "testClass": "com.example.ExternalRun",
                  "state": "Passed",
                  "children": [
                    { "testMethod": "sole", "state": "Passed" }
                  ]
                }
              ]
            }
            """.trimIndent()
        )

        project.service<KensaIndexLoader>().scan(root, "kensa-output")

        val results = project.service<KensaTestResultsService>()
        assertEquals(TestStatus.PASSED, results.getMethodStatus("com.example.ExternalRun", "sole"))
    }

    @Test
    fun `loads even when index html not yet present`() {
        val project = projectFixture.get()
        val tempDir = Files.createTempDirectory("kensa-loader-test").toFile()
        val indicesJson = File(tempDir, "indices.json").apply {
            writeText(
                """
                {
                  "indices": [
                    {
                      "testClass": "com.example.FirstRun",
                      "state": "Passed",
                      "children": [
                        { "testMethod": "sole", "state": "Passed" }
                      ]
                    }
                  ]
                }
                """.trimIndent()
            )
        }

        val vFile = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(indicesJson)
            ?: error("indices.json not visible to VFS")

        project.service<KensaIndexLoader>().loadFromFile(vFile)

        val results = project.service<KensaTestResultsService>()
        assertEquals(TestStatus.PASSED, results.getMethodStatus("com.example.FirstRun", "sole"))
        assertEquals(TestStatus.PASSED, results.getClassStatus("com.example.FirstRun"))
        val expectedIndexHtml = File(tempDir, "index.html").absolutePath
        assertEquals(expectedIndexHtml, results.getIndexPath("com.example.FirstRun"))
    }

    @Test
    fun `file overload loads via plain IO`() {
        val project = projectFixture.get()
        val tempDir = Files.createTempDirectory("kensa-loader-file").toFile()
        val indicesJson = File(tempDir, "indices.json").apply {
            writeText(
                """
                {"indices":[{"testClass":"com.example.IO","state":"Passed",
                "children":[{"testMethod":"x","state":"Passed"}]}]}
                """.trimIndent()
            )
        }

        project.service<KensaIndexLoader>().loadFromFile(indicesJson)

        val results = project.service<KensaTestResultsService>()
        assertEquals(TestStatus.PASSED, results.getMethodStatus("com.example.IO", "x"))
    }

    @Test
    fun `failed and ignored states map correctly`() {
        val project = projectFixture.get()
        val tempDir = Files.createTempDirectory("kensa-states").toFile()
        File(tempDir, "indices.json").also { f ->
            f.writeText(
                """
                {
                  "indices": [
                    {
                      "testClass": "com.example.States",
                      "state": "Failed",
                      "children": [
                        { "testMethod": "ok", "state": "Passed" },
                        { "testMethod": "bad", "state": "Failed" },
                        { "testMethod": "skip", "state": "Skipped" },
                        { "testMethod": "off", "state": "Disabled" },
                        { "testMethod": "ign", "state": "Ignored" }
                      ]
                    }
                  ]
                }
                """.trimIndent()
            )
            project.service<KensaIndexLoader>().loadFromFile(f)
        }

        val r = project.service<KensaTestResultsService>()
        assertEquals(TestStatus.FAILED, r.getClassStatus("com.example.States"))
        assertEquals(TestStatus.PASSED, r.getMethodStatus("com.example.States", "ok"))
        assertEquals(TestStatus.FAILED, r.getMethodStatus("com.example.States", "bad"))
        assertEquals(TestStatus.IGNORED, r.getMethodStatus("com.example.States", "skip"))
        assertEquals(TestStatus.IGNORED, r.getMethodStatus("com.example.States", "off"))
        assertEquals(TestStatus.IGNORED, r.getMethodStatus("com.example.States", "ign"))
    }

    @Test
    fun `unknown state is dropped not errored`() {
        val project = projectFixture.get()
        val tempDir = Files.createTempDirectory("kensa-unknown").toFile()
        File(tempDir, "indices.json").also { f ->
            f.writeText(
                """
                {"indices":[{"testClass":"com.example.U","state":"Quantum",
                "children":[{"testMethod":"m","state":"Maybe"}]}]}
                """.trimIndent()
            )
            project.service<KensaIndexLoader>().loadFromFile(f)
        }

        val r = project.service<KensaTestResultsService>()
        assertNull(r.getClassStatus("com.example.U"))
        assertNull(r.getMethodStatus("com.example.U", "m"))
    }

    @Test
    fun `malformed JSON is logged and swallowed`() {
        val project = projectFixture.get()
        val tempDir = Files.createTempDirectory("kensa-malformed").toFile()
        File(tempDir, "indices.json").also { f ->
            f.writeText("{not valid json")
            project.service<KensaIndexLoader>().loadFromFile(f)
        }

        val expectedIndexHtml = File(tempDir, "index.html").absolutePath
        val r = project.service<KensaTestResultsService>()
        assertFalse(expectedIndexHtml in r.allIndexPaths())
    }

    @Test
    fun `loads site-mode source bundle and points at site root index html`() {
        val project = projectFixture.get()
        val tempParent = Files.createTempDirectory("kensa-site-mode").toFile()
        val siteRoot = File(tempParent, "build/kensa-site").apply { mkdirs() }
        val sourceBundle = File(siteRoot, "sources/uiTest").apply { mkdirs() }
        File(sourceBundle, "indices.json").writeText(
            """{"indices":[{"testClass":"com.example.SiteOnly","state":"Passed",
            "children":[{"testMethod":"runs","state":"Passed"}]}]}"""
        )

        project.service<KensaIndexLoader>().scan(tempParent, "kensa-output")

        val results = project.service<KensaTestResultsService>()
        val entry = results.getIndexEntry("com.example.SiteOnly", "uiTest")
            ?: error("expected entry for site source uiTest")
        assertEquals("uiTest", entry.sourceId)
        assertEquals(File(siteRoot, "index.html").absolutePath, entry.indexHtmlPath)
        assertEquals(sourceBundle.absolutePath, entry.bundleDir)
        assertEquals(TestStatus.PASSED, results.getMethodStatus("com.example.SiteOnly", "runs", "uiTest"))
    }

    @Test
    fun `same class in two source bundles stores both entries`() {
        val project = projectFixture.get()
        val tempParent = Files.createTempDirectory("kensa-multi").toFile()
        val siteRoot = File(tempParent, "build/kensa-site").apply { mkdirs() }
        val ui = File(siteRoot, "sources/uiTest").apply { mkdirs() }
        val acceptance = File(siteRoot, "sources/acceptanceTest").apply { mkdirs() }
        File(ui, "indices.json").writeText(
            """{"indices":[{"testClass":"com.example.Shared","state":"Passed",
            "children":[{"testMethod":"x","state":"Passed"}]}]}"""
        )
        File(acceptance, "indices.json").writeText(
            """{"indices":[{"testClass":"com.example.Shared","state":"Failed",
            "children":[{"testMethod":"x","state":"Failed"}]}]}"""
        )

        project.service<KensaIndexLoader>().loadFromFile(File(ui, "indices.json"))
        project.service<KensaIndexLoader>().loadFromFile(File(acceptance, "indices.json"))

        val results = project.service<KensaTestResultsService>()
        assertEquals(TestStatus.PASSED, results.getClassStatus("com.example.Shared", "uiTest"))
        assertEquals(TestStatus.FAILED, results.getClassStatus("com.example.Shared", "acceptanceTest"))
        assertEquals("uiTest", results.getIndexEntry("com.example.Shared", "uiTest")?.sourceId)
        assertEquals("acceptanceTest", results.getIndexEntry("com.example.Shared", "acceptanceTest")?.sourceId)
    }

    @Test
    fun `recognises site layout without manifest on disk`() {
        val project = projectFixture.get()
        val tempParent = Files.createTempDirectory("kensa-no-manifest").toFile()
        val siteRoot = File(tempParent, "build/kensa-site").apply { mkdirs() }
        val sourceBundle = File(siteRoot, "sources/uiTest").apply { mkdirs() }
        File(sourceBundle, "indices.json").writeText(
            """{"indices":[{"testClass":"com.example.NoManifest","state":"Passed",
            "children":[]}]}"""
        )

        project.service<KensaIndexLoader>().loadFromFile(File(sourceBundle, "indices.json"))

        val results = project.service<KensaTestResultsService>()
        val entry = results.getIndexEntry("com.example.NoManifest", "uiTest")
            ?: error("expected site-source entry even without manifest.json on disk")
        assertEquals("uiTest", entry.sourceId)
        assertEquals(File(siteRoot, "index.html").absolutePath, entry.indexHtmlPath)
    }

    @Test
    fun `isKensaIndicesJson recognises both layouts`() {
        val singleRoot = Files.createTempDirectory("kensa-iso-single").toFile()
        val singleBundle = File(singleRoot, "build/kensa-output").apply { mkdirs() }
        val singleIndices = File(singleBundle, "indices.json").apply { writeText("{}") }

        val siteParent = Files.createTempDirectory("kensa-iso-site").toFile()
        val siteRoot = File(siteParent, "build/kensa-site").apply { mkdirs() }
        val sourceBundle = File(siteRoot, "sources/uiTest").apply { mkdirs() }
        val siteIndices = File(sourceBundle, "indices.json").apply { writeText("{}") }

        val renamedSiteParent = Files.createTempDirectory("kensa-iso-renamed-site").toFile()
        val renamedSiteRoot = File(renamedSiteParent, "build/kensa-output").apply { mkdirs() }
        val renamedSourceBundle = File(renamedSiteRoot, "sources/uiTest").apply { mkdirs() }
        val renamedSiteIndices = File(renamedSourceBundle, "indices.json").apply { writeText("{}") }

        val unrelated = File(Files.createTempDirectory("kensa-iso-other").toFile(), "indices.json").apply { writeText("{}") }

        assertTrue(KensaIndexLoader.isKensaIndicesJson(singleIndices, "kensa-output"))
        assertTrue(KensaIndexLoader.isKensaIndicesJson(siteIndices, "kensa-output"))
        assertTrue(KensaIndexLoader.isKensaIndicesJson(renamedSiteIndices, "kensa-output"))
        assertFalse(KensaIndexLoader.isKensaIndicesJson(unrelated, "kensa-output"))
    }

    @Test
    fun `loads site-mode bundle when site root is renamed`() {
        val project = projectFixture.get()
        val tempParent = Files.createTempDirectory("kensa-renamed-site").toFile()
        val siteRoot = File(tempParent, "build/kensa-output").apply { mkdirs() }
        val sourceBundle = File(siteRoot, "sources/uiTest").apply { mkdirs() }
        File(sourceBundle, "indices.json").writeText(
            """{"indices":[{"testClass":"com.example.Renamed","state":"Passed",
            "children":[{"testMethod":"runs","state":"Passed"}]}]}"""
        )

        project.service<KensaIndexLoader>().scan(tempParent, "kensa-output")

        val results = project.service<KensaTestResultsService>()
        val entry = results.getIndexEntry("com.example.Renamed", "uiTest")
            ?: error("expected entry for renamed-siteRoot source uiTest")
        assertEquals("uiTest", entry.sourceId)
        assertEquals(File(siteRoot, "index.html").absolutePath, entry.indexHtmlPath)
        assertEquals(sourceBundle.absolutePath, entry.bundleDir)
        assertEquals(TestStatus.PASSED, results.getMethodStatus("com.example.Renamed", "runs", "uiTest"))
    }

    @Test
    fun `reloading same index clears stale classes no longer in JSON`() {
        val project = projectFixture.get()
        val tempDir = Files.createTempDirectory("kensa-stale").toFile()
        val indicesJson = File(tempDir, "indices.json")

        indicesJson.writeText(
            """
            {"indices":[
              {"testClass":"com.example.Stays","state":"Passed",
               "children":[{"testMethod":"a","state":"Passed"}]},
              {"testClass":"com.example.Removed","state":"Passed",
               "children":[{"testMethod":"b","state":"Passed"}]}
            ]}
            """.trimIndent()
        )
        // Pin a deterministic mtime so the load gate ("skip if mtime unchanged") doesn't
        // race the file system's coarse-grained timestamp resolution between the two writes.
        indicesJson.setLastModified(1_700_000_000_000L)
        project.service<KensaIndexLoader>().loadFromFile(indicesJson)

        val r = project.service<KensaTestResultsService>()
        assertEquals(TestStatus.PASSED, r.getClassStatus("com.example.Stays"))
        assertEquals(TestStatus.PASSED, r.getClassStatus("com.example.Removed"))

        indicesJson.writeText(
            """
            {"indices":[
              {"testClass":"com.example.Stays","state":"Passed",
               "children":[{"testMethod":"a","state":"Passed"}]}
            ]}
            """.trimIndent()
        )
        indicesJson.setLastModified(1_700_000_001_000L)
        project.service<KensaIndexLoader>().loadFromFile(indicesJson)

        assertEquals(TestStatus.PASSED, r.getClassStatus("com.example.Stays"))
        assertNull(r.getClassStatus("com.example.Removed"))
        assertNull(r.getMethodStatus("com.example.Removed", "b"))
    }

    @Test
    fun `loadFromFile is a no-op when mtime has not advanced`() {
        val project = projectFixture.get()
        val tempDir = Files.createTempDirectory("kensa-mtime-skip").toFile()
        val indicesJson = File(tempDir, "indices.json").apply {
            writeText(
                """{"indices":[{"testClass":"com.example.MtimeFresh","state":"Passed",
                "children":[{"testMethod":"x","state":"Passed"}]}]}"""
            )
            setLastModified(1_700_000_100_000L)
        }

        project.service<KensaIndexLoader>().loadFromFile(indicesJson)

        val results = project.service<KensaTestResultsService>()
        assertEquals(TestStatus.PASSED, results.getClassStatus("com.example.MtimeFresh"))

        // Externally clear the service; if the second load runs, the entry will reappear.
        results.clearForIndexHtml(File(tempDir, "index.html").absolutePath)
        assertNull(results.getClassStatus("com.example.MtimeFresh"))

        // Re-write with new content but keep the same mtime. The load must be skipped.
        indicesJson.writeText(
            """{"indices":[{"testClass":"com.example.MtimeFresh","state":"Failed",
            "children":[{"testMethod":"x","state":"Failed"}]}]}"""
        )
        indicesJson.setLastModified(1_700_000_100_000L)
        project.service<KensaIndexLoader>().loadFromFile(indicesJson)

        assertNull(results.getClassStatus("com.example.MtimeFresh"))
    }

    @Test
    fun `a fresh project loads indices already loaded by another project`() {
        val projectA = projectFixture.get()
        val projectB = reopenedProjectFixture.get()
        val tempDir = Files.createTempDirectory("kensa-reopen").toFile()
        val indicesJson = File(tempDir, "indices.json").apply {
            writeText(
                """{"indices":[{"testClass":"com.example.Reopen","state":"Passed",
                "children":[{"testMethod":"x","state":"Passed"}]}]}"""
            )
            setLastModified(1_700_000_300_000L)
        }

        projectA.service<KensaIndexLoader>().loadFromFile(indicesJson)
        assertEquals(TestStatus.PASSED, projectA.service<KensaTestResultsService>().getClassStatus("com.example.Reopen"))

        // Simulates close + reopen (or a second window on the same directory): the fresh
        // project's results service is empty, so the mtime gate must not skip this load.
        projectB.service<KensaIndexLoader>().loadFromFile(indicesJson)
        assertEquals(TestStatus.PASSED, projectB.service<KensaTestResultsService>().getClassStatus("com.example.Reopen"))
    }

    @Test
    fun `findIndices skips excluded directories`() {
        val root = Files.createTempDirectory("kensa-prune").toFile()

        // A real report under build/ must be found (build is NOT excluded).
        val realBundle = File(root, "mod/build/kensa-output").apply { mkdirs() }
        val real = File(realBundle, "indices.json").apply { writeText("{}") }

        // A would-match report buried in an excluded dir must be skipped, even though its parent
        // dir is literally named kensa-output (so isKensaIndicesJson would otherwise accept it).
        val buried = File(root, "node_modules/pkg/kensa-output").apply { mkdirs() }
        File(buried, "indices.json").apply { writeText("{}") }

        val found = KensaIndexLoader.findIndices(root, "kensa-output").map { it.absolutePath }

        assertTrue(real.absolutePath in found)
        assertEquals(1, found.size)
    }

    @Test
    fun `probeBuildDir finds single and site reports without walking the whole build dir`() {
        val project = projectFixture.get()
        val buildDir = Files.createTempDirectory("kensa-probe").toFile()

        // Noise that a full walk would churn through but the probe must never descend into.
        File(buildDir, "classes/java/main/com/example").apply { mkdirs() }
        File(buildDir, "classes/java/main/com/example/App.class").writeText("noise")
        File(buildDir, "tmp/compileJava").apply { mkdirs() }

        // Single-mode report: <build>/kensa-output/indices.json
        File(buildDir, "kensa-output").mkdirs()
        File(buildDir, "kensa-output/indices.json").writeText(
            """{"indices":[{"testClass":"com.example.SingleProbe","state":"Passed",
            "children":[{"testMethod":"x","state":"Passed"}]}]}"""
        )

        // Site-mode report: <build>/kensa-site/sources/<id>/indices.json (site root name differs).
        File(buildDir, "kensa-site/sources/uiTest").mkdirs()
        File(buildDir, "kensa-site/sources/uiTest/indices.json").writeText(
            """{"indices":[{"testClass":"com.example.SiteProbe","state":"Failed",
            "children":[{"testMethod":"y","state":"Failed"}]}]}"""
        )

        project.service<KensaIndexLoader>().probeBuildDir(buildDir, "kensa-output")

        val results = project.service<KensaTestResultsService>()
        assertEquals(TestStatus.PASSED, results.getMethodStatus("com.example.SingleProbe", "x"))
        assertEquals(TestStatus.FAILED, results.getMethodStatus("com.example.SiteProbe", "y", "uiTest"))
    }

    @Test
    fun `loadFromFile re-loads when mtime advances`() {
        val project = projectFixture.get()
        val tempDir = Files.createTempDirectory("kensa-mtime-advance").toFile()
        val indicesJson = File(tempDir, "indices.json").apply {
            writeText(
                """{"indices":[{"testClass":"com.example.Advance","state":"Passed",
                "children":[{"testMethod":"x","state":"Passed"}]}]}"""
            )
            setLastModified(1_700_000_200_000L)
        }

        project.service<KensaIndexLoader>().loadFromFile(indicesJson)
        val results = project.service<KensaTestResultsService>()
        assertEquals(TestStatus.PASSED, results.getClassStatus("com.example.Advance"))

        indicesJson.writeText(
            """{"indices":[{"testClass":"com.example.Advance","state":"Failed",
            "children":[{"testMethod":"x","state":"Failed"}]}]}"""
        )
        indicesJson.setLastModified(1_700_000_201_000L)
        project.service<KensaIndexLoader>().loadFromFile(indicesJson)

        assertEquals(TestStatus.FAILED, results.getClassStatus("com.example.Advance"))
    }

    @Test
    fun `skips loading while a sibling run marker is unfinished`() {
        val project = projectFixture.get()
        val bundle = Files.createTempDirectory("kensa-gate").toFile()
            .resolve("build/kensa-output").apply { mkdirs() }
        File(bundle, "indices.json").writeText(
            """{"indices":[{"testClass":"com.example.InFlight","state":"Passed",
            "children":[{"testMethod":"m","state":"Passed"}]}]}"""
        )
        File(bundle, "run.json").writeText(
            """{"startedAt":"2026-08-27T10:15:30.00Z","pid":${ProcessHandle.current().pid()},"finishedAt":null}"""
        )

        project.service<KensaIndexLoader>().loadFromFile(File(bundle, "indices.json"))

        val results = project.service<KensaTestResultsService>()
        assertNull(results.getClassStatus("com.example.InFlight"))
        assertEquals(RunPhase.RUNNING, results.activeRuns().single().phase)
    }

    @Test
    fun `loads once the marker is finished and clears the run state`() {
        val project = projectFixture.get()
        val bundle = Files.createTempDirectory("kensa-gate-finish").toFile()
            .resolve("build/kensa-output").apply { mkdirs() }
        File(bundle, "indices.json").writeText(
            """{"indices":[{"testClass":"com.example.Finished","state":"Passed",
            "children":[{"testMethod":"m","state":"Passed"}]}]}"""
        )
        File(bundle, "run.json").writeText(
            """{"startedAt":"2026-08-27T10:15:30.00Z","pid":${ProcessHandle.current().pid()},"finishedAt":null}"""
        )
        val loader = project.service<KensaIndexLoader>()
        loader.loadFromFile(File(bundle, "indices.json"))

        File(bundle, "run.json").writeText(
            """{"startedAt":"2026-08-27T10:15:30.00Z","pid":${ProcessHandle.current().pid()},"finishedAt":"2026-08-27T10:16:02.00Z"}"""
        )
        loader.loadFromFile(File(bundle, "indices.json"))

        val results = project.service<KensaTestResultsService>()
        assertEquals(TestStatus.PASSED, results.getClassStatus("com.example.Finished"))
        assertTrue(results.activeRuns().isEmpty())
    }

    @Test
    fun `loads normally when no run marker exists`() {
        // Pre-0.9.2 bundle: behavior unchanged.
        val project = projectFixture.get()
        val bundle = Files.createTempDirectory("kensa-gate-legacy").toFile()
            .resolve("build/kensa-output").apply { mkdirs() }
        File(bundle, "indices.json").writeText(
            """{"indices":[{"testClass":"com.example.Legacy","state":"Passed",
            "children":[{"testMethod":"m","state":"Passed"}]}]}"""
        )

        project.service<KensaIndexLoader>().loadFromFile(File(bundle, "indices.json"))

        val results = project.service<KensaTestResultsService>()
        assertEquals(TestStatus.PASSED, results.getClassStatus("com.example.Legacy"))
        assertTrue(results.activeRuns().isEmpty())
    }

    @Test
    fun `probeRunMarker records an abandoned run`() {
        val project = projectFixture.get()
        val bundle = Files.createTempDirectory("kensa-probe-abandoned").toFile()
            .resolve("build/kensa-output").apply { mkdirs() }
        File(bundle, "run.json").writeText(
            """{"startedAt":"2026-08-27T10:15:30.00Z","pid":12345,"finishedAt":null}"""
        )

        project.service<KensaIndexLoader>().probeRunMarker(bundle) { false }

        assertEquals(RunPhase.ABANDONED, project.service<KensaTestResultsService>().activeRuns().single().phase)
    }

    @Test
    fun `probeRunMarker with a finished marker loads the indices`() {
        val project = projectFixture.get()
        val bundle = Files.createTempDirectory("kensa-probe-finished").toFile()
            .resolve("build/kensa-output").apply { mkdirs() }
        File(bundle, "indices.json").writeText(
            """{"indices":[{"testClass":"com.example.ProbeDone","state":"Passed",
            "children":[{"testMethod":"m","state":"Passed"}]}]}"""
        )
        File(bundle, "run.json").writeText(
            """{"startedAt":"x","pid":1,"finishedAt":"2026-08-27T10:16:02.00Z"}"""
        )

        project.service<KensaIndexLoader>().probeRunMarker(bundle) { false }

        assertEquals(TestStatus.PASSED, project.service<KensaTestResultsService>().getClassStatus("com.example.ProbeDone"))
    }

    @Test
    fun `probeRunMarker counts written classes for a running bundle`() {
        val project = projectFixture.get()
        val bundle = Files.createTempDirectory("kensa-probe-count").toFile()
            .resolve("build/kensa-output").apply { mkdirs() }
        File(bundle, "run.json").writeText("""{"startedAt":"x","pid":1,"finishedAt":null}""")
        File(bundle, "results").apply { mkdirs() }.also {
            File(it, "com.example.A.json").writeText("{}")
        }

        project.service<KensaIndexLoader>().probeRunMarker(bundle) { true }

        assertEquals(1, project.service<KensaTestResultsService>().activeRuns().single().classesWritten)
    }

    @Test
    fun `probeRunMarker prefers the marker's counts over the results directory`() {
        val project = projectFixture.get()
        val bundle = Files.createTempDirectory("kensa-probe-live-counts").toFile()
            .resolve("build/kensa-output").apply { mkdirs() }
        File(bundle, "run.json").writeText(
            """{"startedAt":"x","pid":1,"finishedAt":null,"classes":12,"passed":40,"failed":1,"disabled":3}"""
        )
        File(bundle, "results").apply { mkdirs() }.also {
            File(it, "com.example.A.json").writeText("{}")
        }

        project.service<KensaIndexLoader>().probeRunMarker(bundle) { true }

        val entry = project.service<KensaTestResultsService>().activeRuns().single()
        assertEquals(12, entry.classesWritten)
        assertEquals(40, entry.passed)
        assertEquals(1, entry.failed)
        assertEquals(3, entry.disabled)
    }

    @Test
    fun `refreshRunStates reclassifies a running bundle whose process died`() {
        val project = projectFixture.get()
        val bundle = Files.createTempDirectory("kensa-refresh").toFile()
            .resolve("build/kensa-output").apply { mkdirs() }
        File(bundle, "run.json").writeText("""{"startedAt":"x","pid":12345,"finishedAt":null}""")
        val loader = project.service<KensaIndexLoader>()
        loader.probeRunMarker(bundle) { true }
        val results = project.service<KensaTestResultsService>()
        assertEquals(RunPhase.RUNNING, results.activeRuns().single().phase)

        loader.refreshRunStates { false }

        assertEquals(RunPhase.ABANDONED, results.activeRuns().single().phase)
    }

    @Test
    fun `probeBuildDir discovers a running bundle with no indices json`() {
        val project = projectFixture.get()
        val buildDir = Files.createTempDirectory("kensa-probe-build").toFile()
        val bundle = File(buildDir, "kensa-output").apply { mkdirs() }
        File(bundle, "run.json").writeText(
            """{"startedAt":"x","pid":${ProcessHandle.current().pid()},"finishedAt":null}"""
        )

        project.service<KensaIndexLoader>().probeBuildDir(buildDir, "kensa-output")

        assertEquals(RunPhase.RUNNING, project.service<KensaTestResultsService>().activeRuns().single().phase)
    }

    @Test
    fun `probeBuildDir ignores run markers in non-bundle dirs`() {
        val project = projectFixture.get()
        val buildDir = Files.createTempDirectory("kensa-probe-other").toFile()
        val notABundle = File(buildDir, "tmp").apply { mkdirs() }
        File(notABundle, "run.json").writeText("""{"startedAt":"x","pid":1,"finishedAt":null}""")

        project.service<KensaIndexLoader>().probeBuildDir(buildDir, "kensa-output")

        assertTrue(project.service<KensaTestResultsService>().activeRuns().isEmpty())
    }

    @Test
    fun `probeRunMarker clears stale run state when run json disappears but the dir survives`() {
        val project = projectFixture.get()
        val bundle = Files.createTempDirectory("kensa-run-json-gone").toFile()
            .resolve("build/kensa-output").apply { mkdirs() }
        val runJson = File(bundle, "run.json").apply {
            writeText("""{"startedAt":"x","pid":${ProcessHandle.current().pid()},"finishedAt":null}""")
        }
        val loader = project.service<KensaIndexLoader>()
        loader.probeRunMarker(bundle) { true }
        val results = project.service<KensaTestResultsService>()
        assertEquals(RunPhase.RUNNING, results.activeRuns().single().phase)

        // run.json deleted (manual delete, or a pre-0.9.2 kensa downgrade wiping the dir contents
        // without writing a marker) but the bundle dir itself is left in place.
        runJson.delete()
        assertTrue(bundle.exists())

        loader.probeRunMarker(bundle) { true }

        assertTrue(results.activeRuns().isEmpty())
    }

    @Test
    fun `a class flagged with errors loads its problems, and a clean reload clears them`() {
        val project = projectFixture.get()
        val bundle = Files.createTempDirectory("kensa-problems").toFile()
        File(bundle, "results").mkdirs()
        File(bundle, "results/com.example.Broken.json").writeText(
            """
            {"testClass":"com.example.Broken","tests":[
              {"testMethod":"a","parseErrors":[{"line":7,"column":8,"message":"Could not parse: for (x in xs) {}"}]}
            ]}
            """.trimIndent()
        )
        val indicesJson = File(bundle, "indices.json")
        indicesJson.writeText(
            """
            {"indices":[
              {"testClass":"com.example.Broken","state":"Passed","hasErrors":true,
               "children":[{"testMethod":"a","state":"Passed","hasErrors":true}]}
            ]}
            """.trimIndent()
        )
        indicesJson.setLastModified(1_700_000_000_000L)
        project.service<KensaIndexLoader>().loadFromFile(indicesJson)

        val r = project.service<KensaTestResultsService>()
        assertEquals(listOf(7), r.problemsForSourceClass("com.example.Broken", null).map { it.line })

        indicesJson.writeText(
            """
            {"indices":[
              {"testClass":"com.example.Broken","state":"Passed",
               "children":[{"testMethod":"a","state":"Passed"}]}
            ]}
            """.trimIndent()
        )
        indicesJson.setLastModified(1_700_000_001_000L)
        project.service<KensaIndexLoader>().loadFromFile(indicesJson)

        assertTrue(r.problemsForSourceClass("com.example.Broken", null).isEmpty())
    }
}
