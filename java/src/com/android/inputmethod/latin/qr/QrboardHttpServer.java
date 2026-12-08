package com.android.inputmethod.latin.qr;

import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/** Small token-protected HTTP endpoint for phone-to-IME text entry. */
public final class QrboardHttpServer extends Thread {
    public static final int PORT = 8766;
    private static final String TAG = "QRboardHTTP";

    public interface InputSink {
        boolean insertText(String text);
        boolean deleteBackward(int utf16Length);
        boolean replaceText(String text, int cursor);
        boolean moveCursor(int cursor);
        boolean setSelection(int start, int end);
        boolean clearText();
        boolean editorAction(String action);
        JSONObject getEditorState();
    }

    private final String mToken;
    private final InputSink mSink;
    private volatile boolean mRunning = true;
    private volatile long mLastPhoneSeen;
    private volatile boolean mBound;
    private volatile ServerSocket mServerSocket;
    private volatile Socket mActiveClient;
    private final String mBindAddress;

    public QrboardHttpServer(final String token, final String bindAddress, final InputSink sink) {
        super("QRboard-HTTP");
        mToken = token;
        mBindAddress = bindAddress;
        mSink = sink;
        setDaemon(true);
    }

    public boolean isPhoneConnected() {
        return System.currentTimeMillis() - mLastPhoneSeen < 2500L;
    }

    public boolean isBound() {
        return mBound;
    }

    public void stopServer() {
        mRunning = false;
        try {
            if (mServerSocket != null) mServerSocket.close();
            if (mActiveClient != null) mActiveClient.close();
        } catch (IOException ignored) {}
        interrupt();
    }

    @Override
    public void run() {
        try (ServerSocket server = new ServerSocket()) {
            mServerSocket = server;
            server.setReuseAddress(true);
            if (!mRunning) return;
            server.bind(new java.net.InetSocketAddress(mBindAddress, PORT));
            mBound = true;
            while (mRunning) {
                try {
                    final Socket client = server.accept();
                    mActiveClient = client;
                    try {
                        if (mRunning) handle(client); else client.close();
                    } finally { mActiveClient = null; }
                } catch (IOException e) {
                    if (mRunning) Log.w(TAG, "Client accept failed", e);
                }
            }
        } catch (IOException e) {
            if (mRunning) Log.e(TAG, "Cannot bind local QRboard server on port " + PORT, e);
        } finally {
            mBound = false;
            mServerSocket = null;
        }
    }

    private void handle(final Socket socket) {
        try (Socket client = socket) {
            client.setSoTimeout(5000);
            final InputStream in = client.getInputStream();
            final OutputStream out = client.getOutputStream();
            final ByteArrayOutputStream headerBytes = new ByteArrayOutputStream();
            int state = 0;
            while (headerBytes.size() < 16384) {
                final int b = in.read();
                if (b < 0) return;
                headerBytes.write(b);
                if ((state == 0 || state == 2) && b == '\r') state++;
                else if ((state == 1 || state == 3) && b == '\n') {
                    state++;
                    if (state == 4) break;
                } else state = b == '\r' ? 1 : 0;
            }

            final String[] lines = headerBytes.toString("ISO-8859-1").split("\r\n");
            if (lines.length == 0) return;
            final String[] request = lines[0].split(" ");
            if (request.length < 2) return;
            final String method = request[0].toUpperCase(Locale.ROOT);
            final String path = request[1];
            int length = 0;
            for (final String line : lines) {
                if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                    try { length = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim()); }
                    catch (NumberFormatException ignored) {}
                }
            }
            if (length < 0 || length > 262144) {
                response(out, 413, "text/plain; charset=utf-8", "Payload too large");
                return;
            }
            final byte[] body = new byte[length];
            int offset = 0;
            while (offset < length) {
                final int count = in.read(body, offset, length - offset);
                if (count < 0) break;
                offset += count;
            }

            if (!mRunning || offset != length) return;
            if (!authorized(path)) {
                response(out, 403, "text/plain; charset=utf-8", "QR-код устарел или недействителен. Отсканируйте актуальный QR-код на телевизоре.");
                return;
            }

            if ("GET".equals(method) && (path.equals("/") || path.startsWith("/?")
                    || path.startsWith("/index.html"))) {
                response(out, 200, "text/html; charset=utf-8", phonePage(mToken));
                return;
            }
            if ("GET".equals(method) && path.startsWith("/state")) {
                final JSONObject stateJson = mSink.getEditorState();
                if (stateJson == null || !stateJson.has("text")) {
                    mLastPhoneSeen = 0;
                    response(out, 409, "application/json; charset=utf-8", "{\"ok\":false}");
                } else {
                    mLastPhoneSeen = System.currentTimeMillis();
                    response(out, 200, "application/json; charset=utf-8", stateJson.toString());
                }
                return;
            }
            if ("POST".equals(method) && path.startsWith("/input")) {
                final JSONObject json = new JSONObject(new String(body, 0, offset,
                        StandardCharsets.UTF_8));
                final String op = json.optString("op", "");
                boolean applied = false;
                if ("insert".equals(op)) {
                    final String text = json.optString("text", "");
                    if (text.length() <= 4096) applied = mSink.insertText(text);
                } else if ("replace".equals(op)) {
                    final String text = json.optString("text", "");
                    if (text.length() <= 30000) {
                        applied = mSink.replaceText(text, Math.max(0, Math.min(text.length(),
                                json.optInt("cursor", text.length()))));
                    }
                } else if ("selection".equals(op)) {
                    applied = mSink.setSelection(Math.max(0, json.optInt("start", 0)),
                            Math.max(0, json.optInt("end", json.optInt("start", 0))));
                } else if ("cursor".equals(op)) {
                    applied = mSink.moveCursor(Math.max(0, Math.min(30000, json.optInt("cursor", 0))));
                } else if ("delete".equals(op)) {
                    applied = mSink.deleteBackward(Math.max(1, Math.min(32, json.optInt("count", 1))));
                } else if ("clear".equals(op)) {
                    applied = mSink.clearText();
                } else if ("action".equals(op)) {
                    applied = mSink.editorAction(json.optString("value", "editor"));
                } else if ("focus".equals(op)) {
                    // Older cached phone pages still send focus during reconnect. Acknowledge
                    // without opening the keyboard; only the TV/editor may show the IME.
                    response(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
                    return;
                } else {
                    response(out, 400, "application/json; charset=utf-8", "{\"ok\":false}");
                    return;
                }
                if (applied) {
                    mLastPhoneSeen = System.currentTimeMillis();
                    response(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
                } else {
                    mLastPhoneSeen = 0;
                    response(out, 409, "application/json; charset=utf-8", "{\"ok\":false}");
                }
                return;
            }
            response(out, 404, "text/plain; charset=utf-8", "Not found");
        } catch (Exception e) {
            Log.w(TAG, "HTTP request failed", e);
        }
    }

    private boolean authorized(final String path) {
        return constantTimeEquals(mToken, queryValue(path, "token"));
    }

    private static String queryValue(final String path, final String key) {
        final int query = path.indexOf('?');
        if (query < 0) return "";
        for (final String part : path.substring(query + 1).split("&")) {
            final String[] pair = part.split("=", 2);
            if (pair.length == 2 && pair[0].equals(key)) {
                try { return URLDecoder.decode(pair[1], "UTF-8"); }
                catch (Exception ignored) { return ""; }
            }
        }
        return "";
    }

    private static boolean constantTimeEquals(final String first, final String second) {
        return first != null && second != null && MessageDigest.isEqual(
                first.getBytes(StandardCharsets.UTF_8), second.getBytes(StandardCharsets.UTF_8));
    }

    private static void response(final OutputStream out, final int code,
            final String contentType, final String body) throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        final String status = code == 200 ? "OK" : code == 400 ? "Bad Request"
                : code == 403 ? "Forbidden" : code == 409 ? "Conflict" : code == 413 ? "Payload Too Large" : "Not Found";
        final String headers = "HTTP/1.1 " + code + " " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.ISO_8859_1));
        out.write(bytes);
        out.flush();
    }

    private static String phonePage(final String token) {
        return
                "<!doctype html><html lang='ru'><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1,maximum-scale=1'>"
                + "<meta name='theme-color' content='#101820'><title>QRboard TV</title><style>"
                + "*{box-sizing:border-box}body{margin:0;padding:16px;background:#101820;color:#fff;font:16px Arial,sans-serif}"
                + ".card{max-width:680px;margin:auto;background:#1c2a36;border:1px solid #344b5e;border-radius:20px;padding:18px;box-shadow:0 12px 32px #0005}"
                + ".header{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:10px}h2{margin:0;font-size:24px}"
                + "textarea{width:100%;min-height:180px;border:2px solid #526779;border-radius:14px;padding:12px;font-size:17px;line-height:1.28;background:#fff;color:#111;resize:vertical;outline:none}"
                + "textarea:focus{border-color:#54c9e8}.actions{display:flex;gap:10px;margin-top:12px}"
                + ".btn{flex:1;min-height:54px;border:0;border-radius:12px;padding:14px 10px;font-size:16px;font-weight:700;background:#54c9e8;color:#07131f}"
                + ".secondary{background:#344b5e;color:#fff}.btn:disabled{opacity:.42}.status{margin-top:13px;color:#9fe3b0;font-size:14px;min-height:18px}.status.offline{color:#ff5c64}"
                + "</style></head><body><div class='card'><div class='header'><h2>QRboard TV</h2></div>"
                + "<textarea id='text' maxlength='30000' placeholder='Введите текст...' spellcheck='false'></textarea>"
                + "<div class='actions'><button class='btn' id='enter' disabled>Ввести</button><button class='btn secondary' id='clear'>Очистить</button></div>"
                + "<div class='status' id='status'>Подключение к ТВ…</div></div><script>"
                + "const token='" + token + "',ta=document.getElementById('text'),statusEl=document.getElementById('status'),enter=document.getElementById('enter'),clear=document.getElementById('clear');"
                + "let ready=false,working=false,composing=false,applying=false,actionPending=false,base=null,hasLocalDraft=false,tokenInvalid=false,reconnectAfter=0;"
                + "const read=()=>({text:ta.value,cursor:ta.selectionStart,selectionStart:ta.selectionStart,selectionEnd:ta.selectionEnd});"
                + "const equal=(a,b)=>!!a&&!!b&&a.text===b.text&&a.selectionStart===b.selectionStart&&a.selectionEnd===b.selectionEnd;"
                + "const clamp=(v,min,max)=>Math.max(min,Math.min(max,v)),num=(v,fallback)=>Number.isFinite(Number(v))?Number(v):fallback;"
                + "const endpoint=p=>p+'?token='+encodeURIComponent(token),wait=ms=>new Promise(resolve=>setTimeout(resolve,ms));"
                + "async function post(obj){const r=await fetch(endpoint('/input'),{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(obj),cache:'no-store'});if(!r.ok){const e=Error('HTTP '+r.status);e.status=r.status;throw e;}return r.json();}"
                + "async function pull(){const r=await fetch(endpoint('/state'),{cache:'no-store'});if(!r.ok){const e=Error('HTTP '+r.status);e.status=r.status;throw e;}const s=await r.json();if(typeof s.text!=='string')throw Error('Нет активного поля');const cursor=clamp(num(s.cursor,0),0,s.text.length),a=clamp(num(s.selectionStart,cursor),0,s.text.length),b=clamp(num(s.selectionEnd,cursor),0,s.text.length);return {text:s.text,cursor,selectionStart:Math.min(a,b),selectionEnd:Math.max(a,b),actionLabel:s.actionLabel||'Ввести'};}"
                + "function apply(s){applying=true;try{if(ta.value!==s.text)ta.value=s.text;const cursor=clamp(num(s.cursor,0),0,ta.value.length),a=clamp(num(s.selectionStart,cursor),0,ta.value.length),b=clamp(num(s.selectionEnd,cursor),0,ta.value.length),start=Math.min(a,b),end=Math.max(a,b);if(ta.selectionStart!==start||ta.selectionEnd!==end)ta.setSelectionRange(start,end);if(s.actionLabel)enter.textContent=s.actionLabel;base=read();hasLocalDraft=false;}finally{applying=false;}}"
                + "function setConnected(value){ready=value;ta.disabled=false;enter.disabled=!value;clear.disabled=false;}"
                + "function setStatus(text,offline){statusEl.textContent=text;statusEl.classList.toggle('offline',!!offline);}"
                + "ta.addEventListener('input',()=>{if(!applying)hasLocalDraft=true;});"
                + "ta.addEventListener('compositionstart',()=>composing=true);ta.addEventListener('compositionend',()=>{composing=false;hasLocalDraft=true;});"
                + "async function connect(){const remote=await pull();const local=read();const pending=hasLocalDraft||(base!==null&&!equal(local,base));if(pending){if(base!==null&&local.text===base.text)await post({op:'selection',start:local.selectionStart,end:local.selectionEnd});else await post({op:'replace',text:local.text,cursor:local.cursor});base=local;hasLocalDraft=false;apply(await pull());}else apply(remote);setConnected(true);setStatus('Подключено');}"
                + "async function tick(){if(working||composing||actionPending||tokenInvalid||Date.now()<reconnectAfter)return;working=true;try{if(!ready){await connect();return;}const local=read();if(!equal(local,base)){if(local.text===base.text)await post({op:'selection',start:local.selectionStart,end:local.selectionEnd});else await post({op:'replace',text:local.text,cursor:local.cursor});base=read();hasLocalDraft=false;setStatus('Синхронизировано');}const before=read(),remote=await pull();if(!composing&&equal(read(),before)&&equal(before,base))apply(remote);setStatus('Подключено');}catch(e){setConnected(false);if(e.status===403){tokenInvalid=true;setStatus('QR-код устарел — отсканируйте актуальный код на ТВ',true);}else setStatus('Отключено',true);}finally{working=false;}}"
                + "enter.addEventListener('click',async()=>{if(!ready||enter.disabled||actionPending)return;actionPending=true;enter.disabled=true;try{while(working)await wait(25);await post({op:'action',value:'editor'});setStatus('Команда отправлена — ожидаю следующее поле…');}catch(e){if(e.status===403){tokenInvalid=true;setStatus('QR-код устарел — отсканируйте актуальный код на ТВ',true);}else setStatus('Отключено',true);}finally{ready=false;reconnectAfter=Date.now()+700;actionPending=false;enter.disabled=true;}});"
                + "clear.addEventListener('click',async()=>{ta.value='';ta.setSelectionRange(0,0);hasLocalDraft=true;if(ready){try{await post({op:'clear'});base=read();hasLocalDraft=false;setStatus('Поле очищено');}catch(e){setConnected(false);setStatus('Отключено',true);}}else setStatus('Отключено',true);});"
                + "function resumeConnection(){if(tokenInvalid)return;ready=false;reconnectAfter=0;tick();}"
                + "window.addEventListener('pageshow',resumeConnection);window.addEventListener('online',resumeConnection);document.addEventListener('visibilitychange',()=>{if(!document.hidden)resumeConnection();});"
                + "setConnected(false);clear.disabled=false;setInterval(tick,400);tick();"
                + "</script></body></html>";
    }
}