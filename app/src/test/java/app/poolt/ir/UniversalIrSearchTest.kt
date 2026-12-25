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
    @Test fun broadlinkPacketUsesKnownTicksAndRejectsBadLength() {
        fun b64(vararg a:Int)=Base64.getEncoder().encodeToString(a.map{it.toByte()}.toByteArray())
        val p=b64(0x26,0,6,0,0,1,0,17,17,17)
        assertArrayEquals(intArrayOf(8407,558,558,558),BroadlinkIrPacket.decode(p))
        assertThrows(IllegalArgumentException::class.java){BroadlinkIrPacket.decode(b64(0x26,0,9,0,17,17))}
        assertThrows(IllegalArgumentException::class.java){BroadlinkIrPacket.decode(b64(0xb2,0,4,0,17,17,17,17))}
    }
}
