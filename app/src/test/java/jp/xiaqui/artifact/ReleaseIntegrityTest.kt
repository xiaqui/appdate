package jp.xiaqui.artifact

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReleaseIntegrityTest {
    private val hash = "ab".repeat(32)
    private val other = "cd".repeat(32)
    private val name = "Forge-Mobile-v0.7.0.apk"
    private val fixture = "$hash  $name\n"

    @Test fun parsesForgeContractAndExactMultiAssetNames() {
        assertEquals(hash, parseExpectedChecksum(fixture.toByteArray(), name))
        val multi = "$fixture$other  app debug.apk\n"
        assertEquals(other, parseExpectedChecksum(multi.toByteArray(), "app debug.apk"))
        assertThrows(ImportFailure::class.java) { parseExpectedChecksum(multi.toByteArray(), "App debug.apk") }
    }

    @Test fun rejectsCorruptionMissingNamesAndAmbiguousLines() {
        for (invalid in listOf("", fixture.trimEnd(), fixture.replace("\n","\r\n"),
            fixture.replace("  ", " "), fixture.replace(hash,hash.uppercase()), fixture + fixture,
            fixture + "$other  ../other.apk\n", fixture + "$other  dir\\other.apk\n",
            fixture + "$other  別.apk\n", "x".repeat(MAX_CHECKSUM_BYTES.toInt() + 1))) {
            assertThrows(ImportFailure::class.java) { parseExpectedChecksum(invalid.toByteArray(), name) }
        }
    }

    @Test fun findsOnlyUniqueAttachmentsAndTreatsInvalidListAsPresent() {
        val apk = JSONObject().put("id", 2).put("name",name)
        val list = JSONObject().put("id", 3).put("name",CHECKSUM_NAME).put("size",fixture.length)
        assertNull(checksumAttachment(listOf(apk),name,2))
        assertEquals(3L, checksumAttachment(listOf(apk,list),name,2)?.id)
        assertEquals(invalidChecksumAsset, checksumAttachment(listOf(apk,list,list),name,2))
        assertEquals(invalidChecksumAsset, checksumAttachment(listOf(apk,list,apk),name,2))
        assertEquals(invalidChecksumAsset, checksumAttachment(listOf(apk,list.put("size",MAX_CHECKSUM_BYTES + 1)),name,2))
    }
}
