package app.poolt.ir

import app.poolt.core.DeviceType
import app.poolt.core.RemoteCommand
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class UniversalIrSearchTest {
    private fun profile(id:String,brand:String,type:DeviceType,code:Int)=IrProfile(id,brand,"Example",type,38000,IrProtocolType.NEC,address=code,commands=mapOf(RemoteCommand.POWER to 1))
    @Test fun unknownBrandMatchesEverySelectedType() {
        val all=listOf(profile("t","LG",DeviceType.TV,1),profile("a","Midea",DeviceType.AIR_CONDITIONER,2),profile("f","Other",DeviceType.FAN,3))
        assertEquals(listOf("a"), universalCandidates(all,emptyList(),DeviceType.AIR_CONDITIONER,"","").map{it.profile!!.id})
        assertEquals(setOf("t","a","f"), universalCandidates(all,emptyList(),null,"","").map{it.profile!!.id}.toSet())
    }
    @Test fun unknownBrandPreservesAlternativesAndKnownBrandFilter() {
        val all=listOf(profile("a","LG",DeviceType.TV,1),profile("b","Sony",DeviceType.TV,1),profile("c","Samsung",DeviceType.TV,2))
        val found=universalCandidates(all,emptyList(),DeviceType.TV,"","")
        assertEquals(3,found.size);assertEquals(2,found.distinctBy{it.scanKey}.size)
        assertEquals("a",universalCandidates(all,emptyList(),DeviceType.TV,"лджи","").single().profile!!.id)
    }
    @Test fun unknownDexpBrandNeverBlocksTvSearch() {
        val samsung=profile("s","Samsung",DeviceType.TV,3).copy(protocol=IrProtocolType.SAMSUNG32)
        val all=listOf(samsung,profile("l","LG",DeviceType.TV,2),profile("a","Midea",DeviceType.AIR_CONDITIONER,4))
        val found=discoveryCandidates(all,emptyList(),DeviceType.TV,"dexp","")
        assertEquals(listOf("l","s"),found.map{it.profile!!.id})
        assertEquals(listOf("l","s"),discoveryCandidates(all,emptyList(),DeviceType.TV,"Дексп","").map{it.profile!!.id})
        assertEquals("LG",found.first().brand) // never mislabel a fallback as exact DEXP
        assertEquals(2,discoveryCandidates(all,emptyList(),DeviceType.TV,"unknown-model","").size)
    }
    @Test fun brandAndModelPrioritizeButNeverExcludeOtherCompatibleDevices() {
        val all=listOf(profile("a","LG",DeviceType.TV,1),profile("b","Sony",DeviceType.TV,2),
            profile("c","LG",DeviceType.TV,3).copy(model="Exact-123"))
        val found=discoveryCandidates(all,emptyList(),DeviceType.TV,"LG","Exact-123")
        assertEquals(listOf("c","a","b"),found.map{it.profile!!.id})
        assertEquals(3,discoveryCandidates(all,emptyList(),null,"","").size)
    }
    @Test fun onlineOnlyAndDistinctRawSignalsAreSearchable() {
        val online=IrCatalogEntry("Test/TV/1.csv","Test","TV","1")
        assertEquals(online,discoveryCandidates(emptyList(),listOf(online),DeviceType.TV,"DEXP","").single().entry)
        fun raw(id:String,timing:Int)=profile(id,"Brand",DeviceType.TV,0).copy(protocol=IrProtocolType.RAW,
            rawCommands=mapOf(RemoteCommand.POWER to IrRawSignal(38000,listOf(9000,timing,560,560))))
        val found=discoveryCandidates(listOf(raw("a",4000),raw("b",4000),raw("c",4500)),emptyList(),DeviceType.TV,"","")
        assertEquals(3,found.size);assertEquals(2,found.distinctBy{it.scanKey}.size)
    }
    @Test fun catalogSearchSupportsBrandModelAndUnknownDexp() {
        val all = listOf(profile("l","LG",DeviceType.TV,1).copy(model="Exact-123"),
            profile("s","Sony",DeviceType.TV,2), profile("a","Midea",DeviceType.AIR_CONDITIONER,3))
        val hints = irSearchHints(all, listOf(IrCatalogEntry("Test/TV/1.csv","Test","TV","1")), DeviceType.TV)
        assertEquals("DEXP", matchingIrHints(hints,"dex").first().brand)
        assertEquals("DEXP", matchingIrHints(hints,"Дексп").first().brand)
        assertEquals(IrSearchHint("LG","Exact-123"), resolveIrHint(hints,"Exact-123"))
        assertEquals(IrSearchHint("LG","Exact-123"), resolveIrHint(hints,"LG Exact-123"))
        assertEquals(IrSearchHint("DEXP","Unknown"), resolveIrHint(hints,"DEXP Unknown"))
        assertEquals(IrSearchHint(""), resolveIrHint(hints,""))
        assertTrue(matchingIrHints(hints,"Midea").isEmpty())
        assertEquals("Test",matchingIrHints(hints,"Tes").first().brand)
    }
    @Test fun broadlinkPacketUsesKnownTicksAndRejectsBadLength() {
        fun b64(vararg a:Int)=Base64.getEncoder().encodeToString(a.map{it.toByte()}.toByteArray())
        val p=b64(0x26,0,6,0,0,1,0,17,17,17)
        assertArrayEquals(intArrayOf(8407,558,558,558),BroadlinkIrPacket.decode(p))
        assertThrows(IllegalArgumentException::class.java){BroadlinkIrPacket.decode(b64(0x26,0,9,0,17,17))}
        assertThrows(IllegalArgumentException::class.java){BroadlinkIrPacket.decode(b64(0xb2,0,4,0,17,17,17,17))}
    }
}
