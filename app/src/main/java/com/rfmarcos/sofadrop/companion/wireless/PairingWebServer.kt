package com.rfmarcos.sofadrop.companion.wireless

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

data class ServerStatus(
    val pairingPort: Int?,
    val connectPort: Int?,
    val busy: Boolean,
    val done: Boolean,
    val error: String?,
    val paired: Boolean = false,
    val hasSavedKey: Boolean = false,
)

data class PairAttemptResult(
    val ok: Boolean,
    val error: String? = null,
)

class PairingWebServer(
    private val preferredPort: Int = DEFAULT_PORT,
    val token: String = generateToken(),
    private val statusProvider: () -> ServerStatus,
    private val pairHandler: (code: String, pairingPort: Int?, connectPort: Int?) -> PairAttemptResult,
    private val connectHandler: (connectPort: Int?) -> PairAttemptResult = { PairAttemptResult(false, "Not supported") },
) {
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var pool: ExecutorService? = null
    @Volatile private var running = false

    val port: Int
        get() = serverSocket?.localPort ?: -1

    fun start(): Int {
        if (running) return port
        val socket = runCatching {
            ServerSocket(preferredPort, 16, InetAddress.getByName("0.0.0.0"))
        }.getOrElse {
            ServerSocket(0, 16, InetAddress.getByName("0.0.0.0"))
        }
        serverSocket = socket
        running = true
        pool = Executors.newCachedThreadPool { r ->
            Thread(r, "SofadropQrHttpWorker").apply { isDaemon = true }
        }
        acceptThread = Thread({
            while (running) {
                try {
                    val client = socket.accept()
                    pool?.execute { handleClient(client) }
                } catch (_: Throwable) {
                    if (!running) break
                }
            }
        }, "SofadropQrHttpAccept").apply {
            isDaemon = true
            start()
        }
        return socket.localPort
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        pool?.shutdownNow()
        pool = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            runCatching {
                s.soTimeout = 10_000
                val input = BufferedInputStream(s.getInputStream())
                val requestLine = readLine(input) ?: return
                val lineParts = requestLine.split(' ')
                if (lineParts.size < 2) {
                    writeResponse(s, 400, "text/plain; charset=utf-8", "Bad Request")
                    return
                }
                val method = lineParts[0].uppercase(Locale.ROOT)
                val rawTarget = lineParts[1]
                val path = rawTarget.substringBefore('?')

                var contentLength = 0
                var acceptLang = ""
                while (true) {
                    val header = readLine(input) ?: break
                    if (header.isEmpty()) break
                    val idx = header.indexOf(':')
                    if (idx > 0) {
                        val name = header.substring(0, idx).trim().lowercase(Locale.ROOT)
                        val value = header.substring(idx + 1).trim()
                        when (name) {
                            "content-length" -> contentLength = value.toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
                            "accept-language" -> acceptLang = value
                        }
                    }
                }

                if (!routeMatchesToken(path, token)) {
                    writeResponse(s, 403, "text/plain; charset=utf-8", "Forbidden")
                    return
                }

                val subPath = path.removePrefix("/s/$token").trimEnd('/')
                when {
                    method == "GET" && subPath.isEmpty() -> {
                        val spanish = acceptLang.lowercase(Locale.ROOT).startsWith("es") ||
                            Locale.getDefault().language == "es"
                        writeResponse(s, 200, "text/html; charset=utf-8", buildHtml(spanish))
                    }
                    method == "GET" && subPath == "/status" -> {
                        val st = statusProvider()
                        writeResponse(s, 200, "application/json; charset=utf-8", statusJson(st))
                    }
                    method == "POST" && subPath == "/pair" -> {
                        val bodyBytes = ByteArray(contentLength)
                        var read = 0
                        while (read < contentLength) {
                            val n = input.read(bodyBytes, read, contentLength - read)
                            if (n <= 0) break
                            read += n
                        }
                        val body = String(bodyBytes, 0, read, StandardCharsets.UTF_8)
                        val params = parseFormParams(body)
                        val code = params["code"]?.trim()
                        val pairingPort = params["pairingPort"]?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }
                        val connectPort = params["connectPort"]?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }

                        if (!isValidPairingCode(code)) {
                            writeResponse(
                                s,
                                400,
                                "application/json; charset=utf-8",
                                """{"ok":false,"error":"Enter the 6-digit pairing code"}""",
                            )
                            return
                        }
                        val resolvedPairingPort = pairingPort ?: statusProvider().pairingPort
                        if (resolvedPairingPort == null || resolvedPairingPort !in 1..65535) {
                            writeResponse(
                                s,
                                400,
                                "application/json; charset=utf-8",
                                """{"ok":false,"error":"Pairing port not detected yet. Open 'Pair device with pairing code' on the TV or enter the port manually."}""",
                            )
                            return
                        }
                        val result = pairHandler(code!!, resolvedPairingPort, connectPort)
                        val httpCode = if (result.ok) 200 else 400
                        val errPart = result.error?.let { ""","error":"${jsonEscape(it)}"""" } ?: ""
                        writeResponse(s, httpCode, "application/json; charset=utf-8", """{"ok":${result.ok}$errPart}""")
                    }
                    method == "POST" && subPath == "/connect" -> {
                        val bodyBytes = ByteArray(contentLength)
                        var read = 0
                        while (read < contentLength) {
                            val n = input.read(bodyBytes, read, contentLength - read)
                            if (n <= 0) break
                            read += n
                        }
                        val body = String(bodyBytes, 0, read, StandardCharsets.UTF_8)
                        val params = parseFormParams(body)
                        val connectPort = params["connectPort"]?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }
                        val result = connectHandler(connectPort)
                        val httpCode = if (result.ok) 200 else 400
                        val errPart = result.error?.let { ""","error":"${jsonEscape(it)}"""" } ?: ""
                        writeResponse(s, httpCode, "application/json; charset=utf-8", """{"ok":${result.ok}$errPart}""")
                    }
                    else -> writeResponse(s, 404, "text/plain; charset=utf-8", "Not Found")
                }
            }
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        while (out.size() < 8192) {
            val b = input.read()
            if (b == -1) return if (out.size() == 0) null else out.toString(StandardCharsets.UTF_8.name())
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }

    private fun writeResponse(socket: Socket, code: Int, contentType: String, body: String) {
        val reason = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            else -> "Error"
        }
        val payload = body.toByteArray(StandardCharsets.UTF_8)
        val headers = (
            "HTTP/1.1 $code $reason\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${payload.size}\r\n" +
                "Cache-Control: no-store\r\n" +
                "Connection: close\r\n\r\n"
            ).toByteArray(StandardCharsets.US_ASCII)
        val out = socket.getOutputStream()
        out.write(headers)
        out.write(payload)
        out.flush()
    }

    private fun statusJson(st: ServerStatus): String {
        val p = st.pairingPort?.toString() ?: "null"
        val c = st.connectPort?.toString() ?: "null"
        val e = st.error?.let { "\"${jsonEscape(it)}\"" } ?: "null"
        return """{"pairingPort":$p,"connectPort":$c,"busy":${st.busy},"done":${st.done},"paired":${st.paired},"hasSavedKey":${st.hasSavedKey},"error":$e}"""
    }

    private fun buildHtml(es: Boolean): String {
        val title = "Sofadrop Companion"
        val subtitle = if (es) {
            "Vinculación inalámbrica de Google TV sin ordenador"
        } else {
            "Wireless Google TV setup without a computer"
        }
        val stepsHtml = if (es) {
            """
            <ol>
              <li>En la TV, abre <b>Opciones para desarrolladores → Depuración inalámbrica</b> y actívala.</li>
              <li>Si es la primera vez, pulsa <b>Vincular dispositivo con código de vinculación</b> y deja esa ventana abierta.</li>
              <li>Escribe aquí el código de 6 dígitos y pulsa <b>Vincular y activar</b>.</li>
            </ol>
            """.trimIndent()
        } else {
            """
            <ol>
              <li>On your TV, open <b>Developer options → Wireless debugging</b> and turn it on.</li>
              <li>If pairing for the first time, select <b>Pair device with pairing code</b> and keep it open.</li>
              <li>Enter the 6-digit code shown on the TV below and tap <b>Pair &amp; Activate</b>.</li>
            </ol>
            """.trimIndent()
        }
        val codeLabel = if (es) "Código de 6 dígitos" else "6-digit pairing code"
        val portsSummary = if (es) "Introducir puertos manualmente (opcional)" else "Enter ports manually (optional)"
        val pairingPortLabel = if (es) "Puerto de vinculación" else "Pairing port"
        val connectPortLabel = if (es) "Puerto de conexión" else "Connection port"
        val btnText = if (es) "Vincular y activar" else "Pair & Activate"
        val connectBtnText = if (es) "Ya vinculado → Conceder permisos ahora" else "Already paired → Grant permissions now"
        val waitDiscovery = if (es) "Buscando Depuración inalámbrica en la TV…" else "Waiting for Wireless debugging on TV…"
        val pairedBannerText = if (es) {
            "¡TV vinculada! Cierra la ventana del código y pulsa «Ya vinculado → Conceder permisos ahora»."
        } else {
            "TV paired! Close the pairing popup and tap 'Already paired → Grant permissions now'."
        }
        val savedKeyBannerText = if (es) {
            "Clave guardada detectada en esta TV. Puedes pulsar directamente «Ya vinculado → Conceder permisos ahora»."
        } else {
            "Saved key detected on this TV. You can tap 'Already paired → Grant permissions now' directly."
        }
        val chipConnect = if (es) "Conexión" else "Connection"
        val chipPairing = if (es) "Vinculación" else "Pairing"
        val pairingBusy = if (es) "Vinculando y concediendo permisos…" else "Pairing and granting permissions…"
        val successMsg = if (es) "¡Listo! Ya puedes volver a Sofadrop Companion en la TV y elegir tu salvapantallas." else "Done! Return to Sofadrop Companion on your TV to choose your screensaver."

        return """
            <!doctype html>
            <html lang="${if (es) "es" else "en"}">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1">
              <title>$title</title>
              <style>
                * { box-sizing: border-box; }
                body { margin: 0; font-family: system-ui, -apple-system, sans-serif; background: #0B0D12; color: #F8FAFC; padding: 20px; }
                .card { max-width: 440px; margin: 0 auto; background: #151A24; border: 1px solid rgba(255,255,255,0.10); border-radius: 18px; padding: 22px; }
                h1 { margin: 0 0 4px; font-size: 22px; }
                .sub { color: #94A3B8; font-size: 14px; margin-bottom: 16px; }
                ol { margin: 0 0 16px; padding-left: 20px; color: #CBD5E1; font-size: 14px; line-height: 1.5; }
                li { margin-bottom: 6px; }
                .status { background: #0B0D12; border: 1px solid rgba(255,255,255,0.12); border-radius: 12px; padding: 12px; font-size: 13px; color: #CBD5E1; margin-bottom: 12px; line-height: 1.4; }
                .ok { border-color: #10B981; color: #6EE7B7; background: rgba(16,185,129,0.08); }
                .err { border-color: #EF4444; color: #FCA5A5; background: rgba(239,68,68,0.08); }
                .chips { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 16px; }
                .chip { flex: 1; min-width: 135px; background: #1C2230; border: 1px solid rgba(255,255,255,0.10); border-radius: 10px; padding: 8px 10px; font-size: 12px; color: #94A3B8; }
                .chip.on { border-color: rgba(52,211,153,0.45); color: #6EE7B7; }
                .chip b { display: block; font-size: 15px; color: #FFFFFF; margin-top: 2px; }
                label { display: block; font-size: 13px; color: #94A3B8; margin-bottom: 6px; }
                input[type="text"], input[type="number"] {
                  width: 100%; padding: 14px; font-size: 22px; letter-spacing: 6px; text-align: center;
                  border-radius: 12px; border: 1px solid #334155; background: #0B0D12; color: #FFFFFF; margin-bottom: 14px;
                }
                details { margin-bottom: 16px; font-size: 13px; color: #94A3B8; }
                details summary { cursor: pointer; padding: 4px 0; }
                details input { font-size: 15px; letter-spacing: 0; text-align: left; padding: 10px; margin-top: 4px; margin-bottom: 10px; }
                .actions { display: flex; flex-direction: column; gap: 10px; }
                button {
                  width: 100%; padding: 14px; font-size: 15px; font-weight: 700; border: 0; border-radius: 12px;
                  background: linear-gradient(135deg, #FB8B2F, #F23C4C); color: #FFFFFF; cursor: pointer;
                }
                button.secondary {
                  background: #1C2230; color: #E2E8F0; border: 1px solid rgba(255,255,255,0.14); font-size: 14px; padding: 12px;
                }
                button:disabled { opacity: 0.55; }
              </style>
            </head>
            <body>
              <div class="card">
                <h1>$title</h1>
                <div class="sub">$subtitle</div>
                $stepsHtml
                <div id="status" class="status">$waitDiscovery</div>
                <div class="chips">
                  <div id="chipC" class="chip">$chipConnect<b>—</b></div>
                  <div id="chipP" class="chip">$chipPairing<b>—</b></div>
                </div>
                <form id="pairForm">
                  <label for="code">$codeLabel</label>
                  <input id="code" name="code" type="text" inputmode="numeric" pattern="[0-9]*" maxlength="6" autocomplete="one-time-code" placeholder="000000" required>
                  <details id="portsDetails">
                    <summary>$portsSummary</summary>
                    <label for="pairingPort">$pairingPortLabel</label>
                    <input id="pairingPort" name="pairingPort" type="number" min="1" max="65535" placeholder="auto">
                    <label for="connectPort">$connectPortLabel</label>
                    <input id="connectPort" name="connectPort" type="number" min="1" max="65535" placeholder="auto">
                  </details>
                  <div id="actions" class="actions">
                    <button id="submitBtn" type="submit">$btnText</button>
                    <button id="connectBtn" type="button" class="secondary" style="display:none">$connectBtnText</button>
                  </div>
                </form>
              </div>
              <script>
                const base = '/s/$token';
                const statusEl = document.getElementById('status');
                const chipC = document.getElementById('chipC');
                const chipP = document.getElementById('chipP');
                const codeEl = document.getElementById('code');
                const pEl = document.getElementById('pairingPort');
                const cEl = document.getElementById('connectPort');
                const detailsEl = document.getElementById('portsDetails');
                const actionsEl = document.getElementById('actions');
                const btn = document.getElementById('submitBtn');
                const connectBtn = document.getElementById('connectBtn');
                let pEdited = false, cEdited = false, finished = false, seenAnyPort = false;
                pEl.addEventListener('input', () => { pEdited = pEl.value.length > 0; });
                cEl.addEventListener('input', () => {
                  cEdited = cEl.value.length > 0;
                  if (cEl.value.trim().length > 0) connectBtn.style.display = 'block';
                });
                setTimeout(() => {
                  if (!finished && !seenAnyPort) detailsEl.open = true;
                }, 3000);

                function renderStatus(st) {
                  if (st.pairingPort || st.connectPort) seenAnyPort = true;
                  if (!pEdited && st.pairingPort) pEl.value = st.pairingPort;
                  if (!cEdited && st.connectPort) cEl.value = st.connectPort;
                  chipC.className = st.connectPort ? 'chip on' : 'chip';
                  chipC.querySelector('b').textContent = st.connectPort ? String(st.connectPort) : '—';
                  chipP.className = st.pairingPort ? 'chip on' : 'chip';
                  chipP.querySelector('b').textContent = st.pairingPort ? String(st.pairingPort) : '—';

                  const showConnect = !st.done && (st.paired || st.hasSavedKey || st.connectPort || cEl.value.trim().length > 0);
                  connectBtn.style.display = showConnect ? 'block' : 'none';
                  const preferConnect = !st.done && (st.paired || (st.hasSavedKey && !!st.connectPort));
                  if (preferConnect) {
                    connectBtn.className = '';
                    btn.className = 'secondary';
                    if (actionsEl.firstElementChild !== connectBtn) actionsEl.insertBefore(connectBtn, btn);
                  } else {
                    btn.className = '';
                    connectBtn.className = 'secondary';
                    if (actionsEl.firstElementChild !== btn) actionsEl.insertBefore(btn, connectBtn);
                  }

                  if (st.done) {
                    finished = true;
                    statusEl.className = 'status ok';
                    statusEl.textContent = ${jsonStringLiteral(successMsg)};
                    btn.disabled = true;
                    connectBtn.disabled = true;
                    return;
                  }
                  if (st.busy) {
                    statusEl.className = 'status';
                    statusEl.textContent = ${jsonStringLiteral(pairingBusy)};
                    btn.disabled = true;
                    connectBtn.disabled = true;
                    return;
                  }
                  btn.disabled = false;
                  connectBtn.disabled = false;
                  if (st.error) {
                    statusEl.className = 'status err';
                    statusEl.textContent = st.error;
                    if (st.paired && !st.connectPort) detailsEl.open = true;
                    return;
                  }
                  if (st.paired) {
                    statusEl.className = 'status ok';
                    statusEl.textContent = ${jsonStringLiteral(pairedBannerText)};
                    return;
                  }
                  if (st.hasSavedKey && st.connectPort) {
                    statusEl.className = 'status ok';
                    statusEl.textContent = ${jsonStringLiteral(savedKeyBannerText)};
                    return;
                  }
                  statusEl.className = (st.pairingPort || st.connectPort) ? 'status ok' : 'status';
                  statusEl.textContent = ${jsonStringLiteral(waitDiscovery)};
                }

                async function poll() {
                  if (finished) return;
                  try {
                    const r = await fetch(base + '/status', { cache: 'no-store' });
                    if (r.ok) renderStatus(await r.json());
                  } catch (_) {}
                }
                setInterval(poll, 1500);
                poll();

                document.getElementById('pairForm').addEventListener('submit', async (e) => {
                  e.preventDefault();
                  btn.disabled = true;
                  connectBtn.disabled = true;
                  statusEl.className = 'status';
                  statusEl.textContent = ${jsonStringLiteral(pairingBusy)};
                  const body = new URLSearchParams({
                    code: codeEl.value.trim(),
                    pairingPort: pEl.value.trim(),
                    connectPort: cEl.value.trim()
                  });
                  try {
                    const r = await fetch(base + '/pair', {
                      method: 'POST',
                      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
                      body: body.toString()
                    });
                    const res = await r.json();
                    if (res.ok) {
                      renderStatus({ done: true });
                    } else {
                      btn.disabled = false;
                      connectBtn.disabled = false;
                      statusEl.className = 'status err';
                      statusEl.textContent = res.error || 'Failed';
                      poll();
                    }
                  } catch (err) {
                    btn.disabled = false;
                    connectBtn.disabled = false;
                    statusEl.className = 'status err';
                    statusEl.textContent = String(err);
                  }
                });

                connectBtn.addEventListener('click', async () => {
                  btn.disabled = true;
                  connectBtn.disabled = true;
                  statusEl.className = 'status';
                  statusEl.textContent = ${jsonStringLiteral(pairingBusy)};
                  const body = new URLSearchParams({ connectPort: cEl.value.trim() });
                  try {
                    const r = await fetch(base + '/connect', {
                      method: 'POST',
                      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
                      body: body.toString()
                    });
                    const res = await r.json();
                    if (res.ok) {
                      renderStatus({ done: true });
                    } else {
                      btn.disabled = false;
                      connectBtn.disabled = false;
                      statusEl.className = 'status err';
                      statusEl.textContent = res.error || 'Failed';
                      detailsEl.open = true;
                    }
                  } catch (err) {
                    btn.disabled = false;
                    connectBtn.disabled = false;
                    statusEl.className = 'status err';
                    statusEl.textContent = String(err);
                  }
                });
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun jsonStringLiteral(value: String): String = "\"${jsonEscape(value)}\""

    companion object {
        const val DEFAULT_PORT = 9097
        private const val MAX_BODY_BYTES = 8192

        fun generateToken(): String {
            val bytes = ByteArray(8)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun isValidPairingCode(code: String?): Boolean {
            val c = code?.trim() ?: return false
            return c.length == 6 && c.all { it in '0'..'9' }
        }

        fun routeMatchesToken(path: String?, token: String): Boolean {
            if (path.isNullOrEmpty() || token.isEmpty()) return false
            val prefix = "/s/$token"
            return path == prefix || path.startsWith("$prefix/")
        }

        fun parseFormParams(body: String?): Map<String, String> {
            if (body.isNullOrBlank()) return emptyMap()
            val out = linkedMapOf<String, String>()
            for (pair in body.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val rawKey = if (eq >= 0) pair.substring(0, eq) else pair
                val rawVal = if (eq >= 0) pair.substring(eq + 1) else ""
                val key = runCatching { URLDecoder.decode(rawKey, "UTF-8") }.getOrDefault(rawKey)
                val value = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
                if (key.isNotEmpty()) out[key] = value
            }
            return out
        }

        fun jsonEscape(value: String): String = buildString(value.length + 8) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
                }
            }
        }
    }
}
