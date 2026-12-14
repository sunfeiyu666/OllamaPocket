package cn.suiwen.mobile;

import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

final class Relay {
    private final byte[] key;
    private final SecureRandom random = new SecureRandom();
    volatile String base;
    private volatile long route;
    private volatile HttpURLConnection activeStream;

    // Wake backoff and release only the obsolete read. The generation continues on the PC.
    void networkChanged(java.util.concurrent.Executor executor) {
        HttpURLConnection old=activeStream;
        route++;
        if(old!=null) executor.execute(old::disconnect);
    }
    private static final String SERVER = "https://[a-z0-9-]+(?:\\.app)?\\.lhr\\.life";

    Relay(String code, String address) {
        if (!code.matches("[a-f0-9]{32}")) throw new IllegalArgumentException("配对码应为 32 位");
        key = new byte[16];
        for (int i = 0; i < 16; i++) key[i] = (byte)Integer.parseInt(code.substring(i*2, i*2+2), 16);
        base = address.matches(SERVER) ? address : "";
    }

    static String id() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private byte[] derive(String usage) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(("suiwen-v1/" + usage).getBytes(StandardCharsets.UTF_8));
    }

    private byte[] seal(JSONObject json) throws Exception {
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(derive("request"), "AES"),
                    new GCMParameterSpec(128, nonce));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(nonce);
        out.write(cipher.doFinal(json.toString().getBytes(StandardCharsets.UTF_8)));
        return Base64.getEncoder().encode(out.toByteArray());
    }

    private JSONObject open(String usage, String data) throws Exception {
        byte[] raw = Base64.getDecoder().decode(data);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(derive(usage), "AES"),
                    new GCMParameterSpec(128, raw, 0, 12));
        return new JSONObject(new String(cipher.doFinal(raw, 12, raw.length-12), StandardCharsets.UTF_8));
    }

    private static final long RECOVERY_MS = 150000;
    private static final int[] DELAYS = {400, 900, 1800, 3000, 5000, 7000};
    private static final class HttpFailure extends IOException {
        final int status;
        HttpFailure(int status) {
            super("HTTP " + status);
            this.status = status;
        }
    }

    static String describe(Exception error) {
        if (error instanceof HttpFailure) {
            int status = ((HttpFailure)error).status;
            if (status == 403) return "连接验证失败，请检查两端时间、远程连接和配对状态";
            if (status == 429) return "请求过于频繁，请稍后重试";
            if (status == 404 || status == 410 || status >= 500)
                return "远程通道暂不可用（HTTP " + status + "），请查看电脑端连接状态";
            return "远程通道返回 HTTP " + status;
        }
        if (error instanceof UnknownHostException) return "无法解析远程地址，请检查手机网络";
        if (error instanceof SocketTimeoutException) return "连接超时，请确认电脑没有休眠且远程连接已开启";
        if (error instanceof javax.net.ssl.SSLException) return "安全连接失败，请检查手机网络和系统时间";
        if (error instanceof java.security.GeneralSecurityException || error instanceof SecurityException)
            return "回复验证失败，请核对电脑端配对状态";
        if (error instanceof ConnectException || error instanceof NoRouteToHostException)
            return "无法连接远程通道，请检查两端网络";
        if (error instanceof EOFException || error instanceof SocketException) return "远程连接已断开";
        if (error instanceof NoAddress) return "未找到有效的电脑地址，请检查电脑端地址同步状态";
        return "未收到有效回复，请查看电脑端连接状态";
    }

    private static final class NoAddress extends IOException {}

    // A discovered URL stays provisional until a response authenticates it.
    private String address(boolean refresh) throws Exception {
        String cached = base;
        if (cached.isEmpty()) return discover();
        if (refresh) {
            try { return discover(); }
            catch (IOException unavailable) { /* Discovery and chat use separate networks. */ }
        }
        return cached;
    }

    private static boolean retryable(Exception problem) {
        if (problem instanceof HttpFailure) {
            int status = ((HttpFailure)problem).status;
            return status==-1 || (status>=300 && status<400) || status == 403 || status == 404 || status == 408 || status == 410 ||
                   status == 429 || status >= 500;
        }
        return problem instanceof IOException;
    }

    static final class Transfer {
        final JSONObject start;
        final JSONObject poll;
        final StreamBuffer buffer=new StreamBuffer();
        final boolean resumable;
        boolean accepted;
        boolean canRetry;
        boolean recovering;
        String confirmedAddress;
        int recoveries;
        long receivedAt;
        Transfer(JSONObject start, boolean resumable) throws org.json.JSONException {
            this.start = start;
            this.resumable = resumable;
            poll = new JSONObject().put("op","poll").put("job",start.getString("job"));
        }
        void received(String address, Listener listener) {
            accepted = true;
            receivedAt = android.os.SystemClock.elapsedRealtime();
            if (recovering || !address.equals(confirmedAddress)) {
                listener.connected(address, recovering);
                recovering = false;
                confirmedAddress = address;
            }
        }
    }

    private HttpURLConnection connection(String url, int timeout) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "Suiwen/2.0");
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setConnectTimeout(6500);
        c.setReadTimeout(timeout);
        return c;
    }

    private void writeRequest(HttpURLConnection c, byte[] data) throws IOException {
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/octet-stream");
        c.setFixedLengthStreamingMode(data.length);
        try (OutputStream out = c.getOutputStream()) { out.write(data); }
    }

    private String readResponse(HttpURLConnection c) throws IOException {
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                if (out.size()+n > 512000) throw new IOException("响应过长");
                out.write(buf, 0, n);
            }
            return out.toString("UTF-8");
        }
    }

    private String fetch(String url, byte[] data, int timeout) throws Exception {
        HttpURLConnection c = connection(url, timeout);
        try {
            if (data != null) writeRequest(c, data);
            int status = c.getResponseCode();
            if (status != 200) throw new HttpFailure(status);
            if (data != null && isHtml(c)) throw new IOException("远程通道返回网页");
            return readResponse(c);
        } finally { c.disconnect(); }
    }

    private static boolean isHtml(HttpURLConnection c) {
        return c.getContentType() != null && c.getContentType().startsWith("text/html");
    }

    interface Listener {
        default void metrics(JSONObject values) {}
        void reconnecting(int attempt);
        void connected(String target, boolean restored);
        void update(String text, String thinking, boolean done);
    }

    // A single authenticated POST carries the entire answer. Each frame is encrypted
    // independently and bound to this request and its position in the stream.
    private String stream(String target, Transfer transfer, Listener listener, java.util.function.BooleanSupplier live)
            throws Exception {
        JSONObject request = new JSONObject((transfer.accepted ? transfer.poll : transfer.start).toString());
        if (transfer.resumable && !transfer.accepted) request.put("ack", true);
        if (transfer.accepted) request.put("cursor",transfer.buffer.cursor());
        String requestId = id();
        request.put("stream", 1).put("id", requestId).put("ts", System.currentTimeMillis()/1000);
        byte[] raw = seal(request);
        HttpURLConnection c = connection(target + "/chat", 15000);
        c.setRequestProperty("Accept", "text/event-stream");
        c.setRequestProperty("Accept-Encoding", "identity");
        activeStream=c;
        try {
            writeRequest(c, raw);
            int status = c.getResponseCode();
            if (status != 200) throw new HttpFailure(status);
            if (isHtml(c)) throw new IOException("远程通道返回网页");
            String mime = c.getContentType();
            if (mime == null || !mime.startsWith("text/event-stream")) {
                JSONObject ack = open("reply", readResponse(c));
                if (!requestId.equals(ack.getString("id"))) throw new SecurityException("回复验证失败");
                if (ack.has("error")) return ack.getString("error");
                base = target;
                transfer.received(target, listener);
                if (ack.has("done")) {
                    if(ack.optBoolean("done")) listener.metrics(ack.optJSONObject("metrics"));
                    listener.update(ack.optString("text"),ack.optString("thinking"),ack.getBoolean("done"));
                    if (ack.getBoolean("done")) return "";
                }
                return null;
            }
            int seq = 0;
            try (BufferedInputStream in = new BufferedInputStream(c.getInputStream())) {
                ByteArrayOutputStream line = new ByteArrayOutputStream();
                while (live.getAsBoolean()) {
                    int ch = in.read();
                    if (ch == -1) throw new EOFException();
                    if (ch != '\n') {
                        if (line.size() >= 512000) throw new IOException("响应过长");
                        if (ch != '\r') line.write(ch);
                        continue;
                    }
                    String event = line.toString("US-ASCII");
                    line.reset();
                    if (event.isEmpty() || event.startsWith(":")) continue;
                    if (!event.startsWith("data: ")) throw new IOException("响应格式异常");
                    JSONObject frame = open("stream", event.substring(6));
                    if (!requestId.equals(frame.getString("id")) || frame.getInt("seq") != seq++)
                        throw new IOException("回复验证失败");
                    base = target;
                    transfer.received(target, listener);
                    if (!frame.optString("error").isEmpty()) return frame.getString("error");
                    transfer.buffer.accept(frame,seq==1);
                    boolean done = frame.getBoolean("done");
                    if(done) listener.metrics(frame.optJSONObject("metrics"));

                    if (done || !frame.getString("text").isEmpty() || !frame.getString("thinking").isEmpty()) {
                        listener.update(transfer.buffer.answer(),transfer.buffer.thoughts(),done);
                    }
                    if (done) return "";
                }
            }
            return "";
        } finally {
            activeStream=null;
            c.disconnect();
        }
    }

    String generate(Transfer transfer, Listener listener, java.util.function.BooleanSupplier live)
            throws Exception {
        transfer.canRetry = false;
        long lostAt = 0, lastRefresh = 0;
        int failures = 0, healthyPolls = 0;
        long lastRoute=route;
        String candidate=null;
        boolean useStream = transfer.start.optInt("stream") == 1;
        boolean immediate = true;
        while (live.getAsBoolean()) {
            long before = android.os.SystemClock.elapsedRealtime();
            long network=route;
            boolean refresh = network!=lastRoute || (failures >= 1
                    && (lastRefresh == 0 || before-lastRefresh >= 5000));
            lastRoute=network;
            if (refresh) lastRefresh = before;
            long receivedBefore = transfer.receivedAt;
            try {
                if(refresh || candidate==null) candidate=address(refresh);
                String target=candidate;
                if (!live.getAsBoolean()) return "";
                if (useStream && (!transfer.accepted || transfer.resumable)) {
                    String result = stream(target, transfer, listener, live);
                    if (result != null) return result;
                    useStream = false;
                }
                if (!transfer.accepted) {
                    JSONObject ack = exchange(target, transfer.start);
                    if (ack.has("error")) return ack.getString("error");
                    if (!ack.optBoolean("started")) throw new IOException("未确认生成");
                    transfer.received(target, listener);
                }
                if (!live.getAsBoolean()) return "";
                JSONObject snapshot = exchange(target, transfer.poll.put("immediate", immediate));
                if (!snapshot.optString("error").isEmpty()) return snapshot.getString("error");
                transfer.received(target, listener);
                boolean done = snapshot.getBoolean("done");
                transfer.buffer.accept(snapshot,true);
                if(done) listener.metrics(snapshot.optJSONObject("metrics"));
                listener.update(snapshot.optString("text"), snapshot.optString("thinking"), done);
                if (done) return "";
                failures = 0;
                lostAt = 0;
                immediate = false;
                if(!useStream && transfer.resumable && transfer.start.optInt("stream")==1
                        && ++healthyPolls>=4) {
                    useStream=true;
                    transfer.recoveries=0;
                    healthyPolls=0;
                }
                // Stay below the bridge's per-minute request limit on the fallback path.
                long wait = 350 - (android.os.SystemClock.elapsedRealtime() - before);
                if (wait > 0) Thread.sleep(wait);
            } catch (Exception failure) {
                if (!live.getAsBoolean()) return "";
                if ((!retryable(failure) && route==network) || Thread.currentThread().isInterrupted()) throw failure;
                healthyPolls=0;
                long now = android.os.SystemClock.elapsedRealtime();
                if (lostAt == 0 || transfer.receivedAt > receivedBefore) {
                    lostAt = now;
                    failures = 0;
                }
                if (now-lostAt >= RECOVERY_MS) {
                    transfer.canRetry = transfer.accepted;
                    throw failure;
                }
                // After two broken streams, use complete snapshots for this job.
                if (route!=network) {
                    useStream=transfer.start.optInt("stream")==1;
                    transfer.recoveries=0;
                } else if (++transfer.recoveries >= 2) useStream = false;
                transfer.recovering = true;
                immediate = true;
                listener.reconnecting(++failures);
                long delay = DELAYS[Math.min(failures-1, DELAYS.length-1)];
                long wake = now + Math.min(delay, RECOVERY_MS - (now-lostAt));
                while (live.getAsBoolean() && route==network) {
                    long left = wake-android.os.SystemClock.elapsedRealtime();
                    if (left <= 0) break;
                    Thread.sleep(Math.min(left, 200));
                }
            }
        }
        return "";
    }

    private String discover() throws Exception {
        StringBuilder topic = new StringBuilder("https://ntfy.sh/sw-");
        byte[] hash = derive("address");
        for (int i=0; i<20; i++) topic.append(String.format(Locale.ROOT, "%02x", hash[i] & 255));
        String records = fetch(topic + "/json?poll=1&since=all", null, 6500);
        long latest = 0;
        String address = "";
        for (String row : records.split("\n")) {
            try {
                JSONObject location = open("location", new JSONObject(row).getString("message"));
                long ts = location.getLong("ts");
                String url = location.getString("url");
                if (url.matches(SERVER) && ts >= latest && Math.abs(ts-System.currentTimeMillis()/1000) < 43200) {
                    address = url;
                    latest = ts;
                }
            } catch (Exception ignored) { /* Ignore unrelated or unauthenticated announcements. */ }
        }
        if (address.isEmpty()) throw new NoAddress();
        return address;
    }

    private JSONObject exchange(String target, JSONObject body) throws Exception {
        String requestId = id();
        JSONObject message = new JSONObject(body.toString());
        message.remove("stream");
        if("models".equals(message.optString("op"))) message.put("client",2);
        message.put("id",requestId).put("ts",System.currentTimeMillis()/1000);
        int timeout = "warm".equals(body.optString("op")) ? 95000 : 20000;
        JSONObject reply = open("reply", fetch(target + "/chat", seal(message), timeout));
        if (!requestId.equals(reply.getString("id"))) throw new SecurityException("回复验证失败");
        base = target;
        return reply;
    }

    JSONObject call(JSONObject body) throws Exception {
        String candidate=null;
        for (int attempt=0; ; attempt++) {
            try {
                if(candidate==null || attempt==1 || attempt==3) candidate=address(attempt>0);
                return exchange(candidate,body);
            } catch (Exception error) {
                int retries="models".equals(body.optString("op"))?3:2;
                if (attempt >= retries || !retryable(error) || "warm".equals(body.optString("op"))) throw error;
                Thread.sleep(DELAYS[attempt]);
            }
        }
    }

    JSONObject checkAddress(String scanned) throws Exception {
        if (!scanned.matches(SERVER)) throw new NoAddress();
        return exchange(scanned, new JSONObject().put("op", "models"));
    }
}
