package de.ictbaden.industrialkioskbrowser.web

import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ictbaden.industrialkioskbrowser.web.Reachability.Answer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.SocketAddress
import java.net.URI

/** With real sockets on this computer. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReachabilityTest {

    private val original = ProxySelector.getDefault()

    @After
    fun tearDown() = ProxySelector.setDefault(original)

    @Test
    fun `a server that takes connections is there, sent is nothing`() {
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            assertEquals(Answer.YES, Reachability.ask("http://127.0.0.1:${server.localPort}/pick/7?a=1|2"))
            server.accept().use { assertEquals("the connection is closed without a byte", -1, it.getInputStream().read()) }
        }
    }

    @Test
    fun `a closed port and an unknown name are not`() {
        val port = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        assertEquals(Answer.NO, Reachability.ask("https://127.0.0.1:$port/"))
        assertEquals(Answer.NO, Reachability.ask("https://server.invalid/"))
    }

    @Test
    fun `behind a proxy it cannot tell`() {
        var asked: URI? = null
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> {
                asked = uri
                return listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("proxy.invalid", 8080)))
            }

            override fun connectFailed(uri: URI, address: SocketAddress, e: IOException) = Unit
        })
        assertEquals(Answer.UNKNOWN, Reachability.ask("https://wms.example.com/pick?user=4711"))
        assertEquals("only the server, not the page", URI("https://wms.example.com:443/"), asked)
        assertEquals(Answer.UNKNOWN, Reachability.ask("no address"))
    }
}
