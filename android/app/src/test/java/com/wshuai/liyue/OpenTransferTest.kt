package com.wshuai.liyue
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.CancellationException

class OpenTransferTest {
    private val bytes=ByteArray(132000){it.toByte()}
    private fun run(size:Long?,header:Long?,stop:Boolean=false):ByteArray {
        val out=ByteArrayOutputStream()
        copyOpenAudio(bytes.inputStream(),out,size,header,{stop}){_,_->}
        return out.toByteArray()
    }
    @Test fun chunked(){assertArrayEquals(bytes,run(null,null))}
    @Test fun metadataOnly(){assertArrayEquals(bytes,run(bytes.size.toLong(),null))}
    @Test fun mismatch(){assertThrows(IllegalStateException::class.java){run(100,200)}}
    @Test fun truncated(){assertThrows(IllegalStateException::class.java){run(200000,null)}}
    @Test fun overflow(){assertThrows(IllegalStateException::class.java){run(null,1234)}}
    @Test fun tooLarge(){assertThrows(IllegalArgumentException::class.java){run(MAX_OPEN_BYTES+1,null)}}
    @Test fun cancel(){assertThrows(CancellationException::class.java){run(null,null,true)}}
}
