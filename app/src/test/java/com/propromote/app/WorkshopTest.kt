package com.propromote.app

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WorkshopTest {
    private val source = listOf("重复","重复","末段")
    private val profile = Profile(model = "test", key = "local-test")

    @Test fun mergeOnlySelectedEvenWhenIdentical() {
        val raw = """{"edits":[{"id":1,"text":"替换"}]}"""
        assertEquals(listOf("重复","替换","末段"),SentenceParser.parse(raw,source,setOf(1)))
    }

    @Test fun rejectInvalidChanges() {
        for (edits in listOf("[]","""[{"id":3,"text":"a"}]""","""[{"id":1,"text":null}]""",
            """[{"id":0,"text":"a"},{"id":0,"text":"b"}]""","""[{"id":1.2,"text":"a"}]""")) {
            assertThrows(BadReply::class.java) {
                SentenceParser.parse("""{"edits":$edits}""",source,if (edits.contains("},{")) setOf(0,1) else setOf(1))
            }
        }
    }

    @Test fun parseWrappedAndStreamed() {
        val raw = """{"sentences":["A,\"B","C"]}"""
        assertEquals(listOf("A,\"B","C"),SentenceParser.parse("前言\n$raw\n尾注",source,emptySet()))
        val parser = SegmentPreview(false)
        assertNull(parser.append("""{"sentences":["A,"""))
        assertEquals("A,\"B",parser.append("""\"B","C"""))
        assertEquals("A,\"B\nC",parser.append(""""]}"""))
    }

    @Test fun migrateAndRoundTrip() {
        val raw = """["旧版",{"id":"x","original":"输入","expanded":"扩充","revisions":[{"instruction":"改","text":"结果"}]}]"""
        val rows = Archive.parse(JSONArray(raw),true,1234)
        assertEquals("legacy-0",rows.first().entry.id)
        val row = rows.last()
        assertEquals("x",row.entry.id)
        assertEquals(listOf("结果"),row.parts(1))
        val copy = Archive.parse(JSONArray().put(Archive.json(row)),false,1234).single()
        assertNotEquals("x",copy.entry.id)
        assertEquals(row.parts(1),copy.parts(1))
        assertEquals("改",copy.versions.single().instruction)
        assertThrows(IllegalArgumentException::class.java) {
            Archive.parse(JSONArray("""[{"parts":[]}]"""),false,1)
        }
    }

    @Test fun restoreDraft() {
        val d = Draft("输入",source,setOf(1),"修改","x",2,listOf(3))
        assertEquals(d,Draft.read(d.json()))
    }

    @Test fun validateSettings() {
        assertEquals("/v1/models",profile.copy(base="https://example.org/v1/chat/completions/").url(true).encodedPath)
        listOf(profile.copy(base="http://example.org"),profile.copy(base="https://"),
            profile.copy(extra="""{"stream":true}"""),profile.copy(extra="[]")).forEach { p ->
            assertThrows(IllegalArgumentException::class.java) { p.validate() }
        }
    }

    private fun withServer(block: suspend (MockWebServer,PromptService) -> Unit) {
        MockWebServer().use { server ->
            server.start()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url("/chat")).build())
            }.build()
            runBlocking { block(server,PromptService(ApiClient(http))) }
        }
    }

    @Test fun downgradeThenReadStream() = withServer { server, service ->
        server.enqueue(MockResponse().setResponseCode(400).setBody("unsupported response_format"))
        server.enqueue(MockResponse().setResponseCode(422).setBody("unsupported json_object"))
        val chunk = """{"choices":[{"delta":{"content":"{\"sentences\":[\"OK\"]}"}}]}"""
        server.enqueue(MockResponse().setHeader("Content-Type","text/event-stream")
            .setBody("data: $chunk\n\ndata: {\"usage\":{\"total_tokens\":9},\"choices\":[]}\n\ndata: [DONE]\n\n"))
        val result = service.generate(profile,"test",emptyList(),emptySet(),"") {}
        assertEquals(listOf("OK"),result.parts)
        assertEquals(9,result.tokens)
        val bodies = List(3) { JSONObject(server.takeRequest().body.readUtf8()) }
        assertEquals("json_schema",bodies[0].getJSONObject("response_format").getString("type"))
        assertEquals("json_object",bodies[1].getJSONObject("response_format").getString("type"))
        assertFalse(bodies[2].has("response_format"))
    }

    @Test fun noRetryOnUncertainFailure() = withServer { server, service ->
        server.enqueue(MockResponse().setResponseCode(503))
        val error = runCatching { service.generate(profile,"test",emptyList(),emptySet(),"") {} }.exceptionOrNull()
        assertTrue(error is HttpFailure)
        assertEquals(1,server.requestCount)
    }

    @Test fun highlightChangesWithoutMarkingShiftedLines() {
        assertEquals(setOf(1),changedIndices(source,listOf("重复","替换","末段")))
        assertEquals(setOf(0),changedIndices(source,listOf("新增")+source))
        assertEquals(emptySet<Int>(),changedIndices(source,listOf("重复","末段")))
        assertEquals(emptySet<Int>(),changedIndices(emptyList(),source))
    }

    @Test fun noSelectionEditsWholePrompt() {
        val messages = PromptService(ApiClient()).messages(profile,"",source,emptySet(),"润色")
        assertTrue(messages.getJSONObject(0).getString("content").contains("完整提示词"))
        assertEquals(listOf("新版"),SentenceParser.parse("""{"sentences":["新版"]}""",source,emptySet()))
    }

    @Test fun undoOnceEvenWhenParentIsAnotherRevision() {
        val d = Draft("输入", source, id = "work", version = 4, result = true, tokens = 63, previousTokens = 32)
        val restored = Draft.read(d.json()).restored(2, listOf("旧版"))
        val reopened = Draft.read(restored.json())
        assertEquals(32,reopened.tokens)
        assertFalse(reopened.canUndo)
        assertThrows(IllegalArgumentException::class.java) { reopened.restored(1,source) }
        assertTrue(Draft("输入",source,version = 5,result = true).canUndo)
    }

    @Test fun underlineOffsetsFollowCopiedText() {
        val after = listOf("重复","修改\n内容","末段","增加")
        val ranges = changedRanges(source,after)
        assertEquals(listOf("修改\n内容","增加"),ranges.map { after.fullText().substring(it) })
        assertTrue(changedRanges(source,source).isEmpty())
    }
}
