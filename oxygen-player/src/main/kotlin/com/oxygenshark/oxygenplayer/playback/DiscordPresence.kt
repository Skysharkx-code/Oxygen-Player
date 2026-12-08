package com.oxygenshark.oxygenplayer.playback

import com.oxygenshark.oxygenplayer.data.Track
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SocketChannel
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Discord Rich Presence: показывает в профиле Discord, что сейчас играет.
 *
 * Чтобы заработало, создайте приложение на https://discord.com/developers/applications,
 * скопируйте его Application ID и впишите в DISCORD_CLIENT_ID ниже. Discord должен быть запущен.
 * Без ID функция просто отключена.
 */
const val DISCORD_CLIENT_ID = "1568927648355192943"

/**
 * Имя картинки, загруженной в Developer Portal → Rich Presence → Art Assets.
 * Обложки отдельных треков через локальный RPC Discord не передаются, поэтому показывается логотип.
 */
const val DISCORD_LARGE_IMAGE = "oxygen_player"

class DiscordPresence(private val clientId: String) {
    private var channel: SocketChannel? = null
    private var lastSent = ""
    private var lastConnectAttempt = 0L
    private val io: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "discord-rpc").apply { isDaemon = true } }

    val enabled: Boolean get() = clientId.isNotBlank()

    /** Обновляет статус. Отправляет данные только при смене трека или паузы. */
    fun update(track: Track?, playing: Boolean, positionMs: Long, durationMs: Long) {
        if (!enabled) return
        val key = if (track == null) "none" else "${track.id}|$playing|$durationMs"
        if (key == lastSent) return
        lastSent = key
        io.execute {
            if (!ensureConnected()) return@execute
            val activity = if (track == null) {
                "null"
            } else {
                val now = System.currentTimeMillis()
                val timestamps = if (playing && durationMs > 0) {
                    val start = now - positionMs
                    ""","timestamps":{"start":$start,"end":${start + durationMs}}"""
                } else {
                    ""
                }
                """{"details":"${escape(track.title.ifBlank { "Oxygen Player" }).take(120)}",""" +
                    """"state":"${escape(track.artist.ifBlank { if (playing) "Играет" else "Пауза" }).take(120)}",""" +
                    """"instance":false,"assets":{"large_image":"$DISCORD_LARGE_IMAGE","large_text":"Oxygen Player"}$timestamps}"""
            }
            val payload = """{"cmd":"SET_ACTIVITY","args":{"pid":${ProcessHandle.current().pid()},"activity":$activity},"nonce":"${UUID.randomUUID()}"}"""
            runCatching { send(1, payload); readFrame() }
                .onFailure { channel?.close(); channel = null }
        }
    }

    private fun ensureConnected(): Boolean {
        if (channel?.isOpen == true) return true
        val now = System.currentTimeMillis()
        // Не пытаемся подключаться чаще раза в 15 секунд, пока Discord не запущен.
        if (now - lastConnectAttempt < 15_000) return false
        lastConnectAttempt = now

        val dir = System.getenv("XDG_RUNTIME_DIR") ?: return false
        // Обычная установка, Flatpak и Snap держат сокет в разных папках.
        val bases = listOf(dir, "$dir/app/com.discordapp.Discord", "$dir/snap.discord")
        for (base in bases) for (i in 0..9) {
            val socket = File(base, "discord-ipc-$i")
            if (!socket.exists()) continue
            runCatching {
                val ch = SocketChannel.open(StandardProtocolFamily.UNIX)
                ch.connect(UnixDomainSocketAddress.of(socket.toPath()))
                channel = ch
                send(0, """{"v":1,"client_id":"$clientId"}""")
                readFrame() // READY от Discord
                return true
            }.onFailure { channel = null }
        }
        return false
    }

    /** Кадр Discord: 4 байта опкод и 4 байта длина (little-endian), затем JSON. */
    private fun send(opcode: Int, json: String) {
        val data = json.toByteArray(Charsets.UTF_8)
        val buf = ByteBuffer.allocate(8 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(opcode).putInt(data.size).put(data).flip()
        val ch = channel ?: error("not connected")
        while (buf.hasRemaining()) ch.write(buf)
    }

    private fun readFrame(): String {
        val ch = channel ?: error("not connected")
        val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        while (header.hasRemaining()) if (ch.read(header) < 0) error("closed")
        header.flip()
        header.getInt()
        val len = header.getInt()
        val body = ByteBuffer.allocate(len)
        while (body.hasRemaining()) if (ch.read(body) < 0) error("closed")
        return String(body.array(), Charsets.UTF_8)
    }

    private fun escape(s: String): String = buildString {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                else -> if (ch < ' ') append(String.format("\\u%04x", ch.code)) else append(ch)
            }
        }
    }
}
