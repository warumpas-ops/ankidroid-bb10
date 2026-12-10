package com.ankibb10.sync;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import javax.net.ssl.HttpsURLConnection;

public class AnkiWebSyncClient {
    private static final String TAG = "AnkiWebSyncClient";

    private static final String CLIENT_VER = "ankidroid,2.16.4,android";
    private static final String USER_AGENT = "AnkiAndroid/2.16.4";

    private String mSyncBase;
    private String mHostKey;

    public AnkiWebSyncClient(String syncBase) {
        String base = syncBase.trim();
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (!base.endsWith("/sync")) base = base + "/sync";
        this.mSyncBase = base;
    }

    public String authenticate(String username, String password) throws Exception {
        JSONObject creds = new JSONObject();
        creds.put("u", username);
        creds.put("p", password);
        byte[] gzippedCreds = gzipBytes(creds.toString().getBytes("UTF-8"));

        String boundary = "----AnkiSync" + System.currentTimeMillis();
        HttpURLConnection conn = openConnection(mSyncBase + "/hostKey", "POST");
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        conn.setDoOutput(true);

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        // 1. field c = 1
        writeField(body, boundary, "c", "1");
        // 2. field data = gzipped JSON
        writeFileField(body, boundary, "data", "data", gzippedCreds);
        writeBoundaryEnd(body, boundary);

        byte[] requestData = body.toByteArray();
        conn.setFixedLengthStreamingMode(requestData.length);

        OutputStream os = conn.getOutputStream();
        os.write(requestData);
        os.flush();
        os.close();

        int code = conn.getResponseCode();
        Log.i(TAG, "Auth response code: " + code);

        if (code == 403) {
            conn.disconnect();
            throw new Exception("Invalid AnkiWeb email or password.");
        }

        if (code != 200) {
            String err = tryReadError(conn);
            conn.disconnect();
            throw new Exception("Authentication failed (HTTP " + code + "): " + err);
        }

        String respStr = readString(conn.getInputStream());
        conn.disconnect();

        JSONObject json = new JSONObject(respStr);
        if (!json.has("key") || json.getString("key").isEmpty()) {
            throw new Exception("Authentication response did not contain a session key.");
        }

        mHostKey = json.getString("key");

        // Update cluster URL if hostNum is returned (e.g. hostNum=10 -> sync10.ankiweb.net)
        if (json.has("hostNum")) {
            int hostNum = json.optInt("hostNum", 0);
            if (hostNum > 0) {
                mSyncBase = "https://sync" + hostNum + ".ankiweb.net/sync";
                Log.i(TAG, "Using cluster URL: " + mSyncBase);
            }
        } else if (json.has("syncUrl")) {
            String rawUrl = json.getString("syncUrl").trim();
            if (rawUrl.endsWith("/")) rawUrl = rawUrl.substring(0, rawUrl.length() - 1);
            if (!rawUrl.endsWith("/sync")) rawUrl = rawUrl + "/sync";
            mSyncBase = rawUrl;
            Log.i(TAG, "Using syncUrl: " + mSyncBase);
        }

        Log.i(TAG, "Authenticated successfully, hostKey obtained");
        return mHostKey;
    }

    /**
     * Call /sync/abort to clear any stuck pending transaction on the server.
     * Always safe to call even if the server has no pending transaction — returns OK either way.
     * This fixes HTTP 409 errors on subsequent /download calls.
     */
    public void abortSync() {
        if (mHostKey == null || mHostKey.isEmpty()) return;
        try {
            String boundary = "----AnkiSync" + System.currentTimeMillis();
            HttpURLConnection conn = openConnection(mSyncBase + "/abort", "POST");
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            conn.setDoOutput(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(15000);

            ByteArrayOutputStream body = new ByteArrayOutputStream();
            writeField(body, boundary, "k", mHostKey);
            writeField(body, boundary, "v", CLIENT_VER);
            writeField(body, boundary, "c", "1");
            writeBoundaryEnd(body, boundary);

            byte[] requestData = body.toByteArray();
            conn.setFixedLengthStreamingMode(requestData.length);
            OutputStream os = conn.getOutputStream();
            os.write(requestData);
            os.flush();
            os.close();

            int code = conn.getResponseCode();
            Log.i(TAG, "Abort response code: " + code);
            try {
                if (code == 200) {
                    InputStream is = conn.getInputStream();
                    byte[] b = new byte[1024];
                    while (is.read(b) != -1) {}
                    is.close();
                } else {
                    InputStream es = conn.getErrorStream();
                    if (es != null) {
                        byte[] b = new byte[1024];
                        while (es.read(b) != -1) {}
                        es.close();
                    }
                }
            } catch (Exception ignored) {}
            conn.disconnect();
        } catch (Exception e) {
            // Abort is best-effort — ignore errors, just log
            Log.w(TAG, "Abort sync call failed (ignored): " + e.getMessage());
        }
    }

    public JSONObject getMeta() throws Exception {
        if (mHostKey == null || mHostKey.isEmpty()) {
            throw new Exception("No session key available");
        }
        String boundary = "----AnkiSync" + System.currentTimeMillis();
        HttpURLConnection conn = openConnection(mSyncBase + "/meta", "POST");
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        conn.setDoOutput(true);
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(30000);

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writeField(body, boundary, "k", mHostKey);
        writeField(body, boundary, "v", CLIENT_VER);
        writeField(body, boundary, "c", "1");
        writeBoundaryEnd(body, boundary);

        byte[] requestData = body.toByteArray();
        conn.setFixedLengthStreamingMode(requestData.length);

        OutputStream os = conn.getOutputStream();
        os.write(requestData);
        os.flush();
        os.close();

        int code = conn.getResponseCode();
        Log.i(TAG, "Meta response code: " + code);

        if (code == 403) {
            conn.disconnect();
            throw new Exception("SESSION_EXPIRED");
        }

        if (code != 200) {
            String err = tryReadError(conn);
            conn.disconnect();
            throw new Exception("Meta failed (HTTP " + code + "): " + err);
        }

        String respStr = readString(conn.getInputStream());
        conn.disconnect();
        return new JSONObject(respStr);
    }

    public void downloadCollection(String destPath) throws Exception {
        String boundary = "----AnkiSync" + System.currentTimeMillis();
        HttpURLConnection conn = openConnection(mSyncBase + "/download", "POST");
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        conn.setDoOutput(true);
        conn.setConnectTimeout(60000);
        conn.setReadTimeout(180000);

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writeField(body, boundary, "k", mHostKey);
        writeField(body, boundary, "v", CLIENT_VER);
        writeField(body, boundary, "c", "1");
        writeBoundaryEnd(body, boundary);

        byte[] requestData = body.toByteArray();
        conn.setFixedLengthStreamingMode(requestData.length);

        OutputStream os = conn.getOutputStream();
        os.write(requestData);
        os.flush();
        os.close();

        int code = conn.getResponseCode();
        Log.i(TAG, "Download response code: " + code);

        if (code != 200) {
            String err = tryReadError(conn);
            conn.disconnect();
            throw new Exception("Download failed (HTTP " + code + "): " + err);
        }

        File tempFile = new File(destPath + ".tmp");
        if (tempFile.exists()) tempFile.delete();
        tempFile.getParentFile().mkdirs();

        InputStream in = conn.getInputStream();
        // Check if stream is gzipped
        String enc = conn.getHeaderField("Content-Encoding");
        InputStream is = "gzip".equalsIgnoreCase(enc) ? new GZIPInputStream(in) : in;

        FileOutputStream fos = new FileOutputStream(tempFile);
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) {
            fos.write(buf, 0, n);
        }
        fos.flush();
        fos.close();
        is.close();
        conn.disconnect();

        // If file is still gzipped (e.g. server sent gzip without header)
        if (isGzipFile(tempFile)) {
            Log.i(TAG, "Decompressing gzipped temp file");
            File unzipped = new File(destPath + ".tmp2");
            GZIPInputStream gis = new GZIPInputStream(new FileInputStream(tempFile));
            FileOutputStream uos = new FileOutputStream(unzipped);
            while ((n = gis.read(buf)) != -1) {
                uos.write(buf, 0, n);
            }
            uos.flush();
            uos.close();
            gis.close();
            tempFile.delete();
            tempFile = unzipped;
        }

        File dest = new File(destPath);
        if (dest.exists()) dest.delete();
        File wal = new File(destPath + "-wal");
        if (wal.exists()) wal.delete();
        File shm = new File(destPath + "-shm");
        if (shm.exists()) shm.delete();

        if (!tempFile.renameTo(dest)) {
            // Fallback copy
            copyFile(tempFile, dest);
            tempFile.delete();
        }

        if (!dest.exists() || dest.length() < 100) {
            throw new Exception("Downloaded collection is empty or corrupt");
        }

        Log.i(TAG, "Collection saved to " + destPath + " (" + dest.length() + " bytes)");
    }

    public void uploadCollection(String dbPath) throws Exception {
        File dbFile = new File(dbPath);
        if (!dbFile.exists()) throw new Exception("Database file not found: " + dbPath);

        // 1. Gzip compress collection to a temporary disk file with a small 8KB buffer (NO OutOfMemory!)
        File tempGz = new File(dbPath + ".upload.gz");
        if (tempGz.exists()) tempGz.delete();

        FileInputStream fis = new FileInputStream(dbFile);
        FileOutputStream fos = new FileOutputStream(tempGz);
        GZIPOutputStream gzos = new GZIPOutputStream(fos);
        byte[] buf = new byte[8192];
        int n;
        while ((n = fis.read(buf)) != -1) {
            gzos.write(buf, 0, n);
        }
        gzos.finish();
        gzos.flush();
        gzos.close();
        fis.close();

        // 2. Build multipart prefix and suffix, then assemble into one exact-length temp file
        String boundary = "----AnkiSync" + System.currentTimeMillis();
        String CRLF = "\r\n";

        ByteArrayOutputStream prefixBuf = new ByteArrayOutputStream();
        writeField(prefixBuf, boundary, "k", mHostKey);
        writeField(prefixBuf, boundary, "v", CLIENT_VER);
        writeField(prefixBuf, boundary, "c", "1");
        // File field header for gzipped collection
        prefixBuf.write(("--" + boundary + CRLF).getBytes("ASCII"));
        prefixBuf.write(("Content-Disposition: form-data; name=\"data\"; filename=\"data\"" + CRLF).getBytes("ASCII"));
        prefixBuf.write(("Content-Type: application/octet-stream" + CRLF + CRLF).getBytes("ASCII"));

        ByteArrayOutputStream suffixBuf = new ByteArrayOutputStream();
        suffixBuf.write((CRLF + "--" + boundary + "--" + CRLF).getBytes("ASCII"));

        byte[] prefix = prefixBuf.toByteArray();
        byte[] suffix = suffixBuf.toByteArray();

        File tempMultipart = new File(dbPath + ".upload.mp");
        if (tempMultipart.exists()) tempMultipart.delete();
        FileOutputStream mpOut = new FileOutputStream(tempMultipart);
        try {
            mpOut.write(prefix);
            FileInputStream gzIn = new FileInputStream(tempGz);
            try {
                while ((n = gzIn.read(buf)) != -1) {
                    mpOut.write(buf, 0, n);
                }
            } finally {
                gzIn.close();
            }
            mpOut.write(suffix);
            mpOut.flush();
        } finally {
            mpOut.close();
            tempGz.delete();
        }

        long totalLength = tempMultipart.length();
        HttpURLConnection conn = openConnection(mSyncBase + "/upload", "POST");
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        conn.setDoOutput(true);
        conn.setConnectTimeout(60000);
        conn.setReadTimeout(300000);
        if (android.os.Build.VERSION.SDK_INT >= 19) {
            conn.setFixedLengthStreamingMode(totalLength);
        } else {
            conn.setFixedLengthStreamingMode((int) totalLength);
        }

        OutputStream os = conn.getOutputStream();
        FileInputStream mpIn = new FileInputStream(tempMultipart);
        long remaining = totalLength;
        try {
            while (remaining > 0) {
                int toRead = (int) Math.min(buf.length, remaining);
                n = mpIn.read(buf, 0, toRead);
                if (n == -1) break;
                os.write(buf, 0, n);
                remaining -= n;
            }
            os.flush();
        } finally {
            mpIn.close();
            os.close();
            tempMultipart.delete();
        }

        int code = conn.getResponseCode();
        Log.i(TAG, "Upload response code: " + code);

        if (code == 403) {
            conn.disconnect();
            throw new Exception("SESSION_EXPIRED: AnkiWeb session expired. Please reconnect your account.");
        }

        if (code != 200) {
            String err = tryReadError(conn);
            conn.disconnect();
            throw new Exception("Upload failed (HTTP " + code + "): " + err);
        }

        // AnkiWeb returns HTTP 200 even for errors — must check the response body
        String respBody = "";
        try {
            respBody = readString(conn.getInputStream()).trim();
        } catch (Exception ignored) {}
        conn.disconnect();

        Log.i(TAG, "Upload response body: " + respBody);

        if (!"OK".equalsIgnoreCase(respBody) && !respBody.isEmpty()) {
            if ("hostKey".equalsIgnoreCase(respBody) || "forbidden".equalsIgnoreCase(respBody)) {
                throw new Exception("SESSION_EXPIRED: AnkiWeb session expired. Please reconnect your account.");
            }
            if (respBody.toLowerCase().contains("corrupt") || respBody.toLowerCase().contains("error")) {
                throw new Exception("Upload rejected by AnkiWeb: " + respBody);
            }
        }
        Log.i(TAG, "Collection upload completed successfully (" + dbFile.length() + " bytes), response: " + respBody);
    }

    private HttpURLConnection openConnection(String url, String method) throws IOException {
        URL u = new URL(url);
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        if (conn instanceof HttpsURLConnection) {
            TLSSocketFactory.enableTLS((HttpsURLConnection) conn);
        }
        conn.setRequestMethod(method);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(60000);
        conn.setUseCaches(false);
        return conn;
    }

    private void writeField(OutputStream os, String boundary, String name, String value) throws IOException {
        os.write(("--" + boundary + "\r\n").getBytes("ASCII"));
        os.write(("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n").getBytes("ASCII"));
        os.write((value + "\r\n").getBytes("UTF-8"));
    }

    private void writeFileField(OutputStream os, String boundary, String fieldName, String filename, byte[] data) throws IOException {
        os.write(("--" + boundary + "\r\n").getBytes("ASCII"));
        os.write(("Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + filename + "\"\r\n").getBytes("ASCII"));
        os.write(("Content-Type: application/octet-stream\r\n\r\n").getBytes("ASCII"));
        os.write(data);
        os.write(("\r\n").getBytes("ASCII"));
    }

    private void writeBoundaryEnd(OutputStream os, String boundary) throws IOException {
        os.write(("--" + boundary + "--\r\n").getBytes("ASCII"));
    }

    private String readString(InputStream is) throws IOException {
        BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        return sb.toString();
    }

    private String tryReadError(HttpURLConnection conn) {
        try {
            InputStream es = conn.getErrorStream();
            return es != null ? readString(es) : "";
        } catch (Exception e) {
            return "";
        }
    }

    private byte[] gzipBytes(byte[] in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        GZIPOutputStream gzos = new GZIPOutputStream(baos);
        gzos.write(in);
        gzos.finish();
        gzos.close();
        return baos.toByteArray();
    }

    private byte[] gzipFile(String path) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        GZIPOutputStream gzos = new GZIPOutputStream(baos);
        FileInputStream fis = new FileInputStream(path);
        byte[] buf = new byte[8192];
        int n;
        while ((n = fis.read(buf)) != -1) gzos.write(buf, 0, n);
        fis.close();
        gzos.finish();
        gzos.close();
        return baos.toByteArray();
    }

    private boolean isGzipFile(File f) {
        try {
            FileInputStream fis = new FileInputStream(f);
            byte[] magic = new byte[2];
            int r = fis.read(magic);
            fis.close();
            return r == 2 && (magic[0] == (byte) 0x1f) && (magic[1] == (byte) 0x8b);
        } catch (Exception e) {
            return false;
        }
    }

    private void copyFile(File src, File dst) throws IOException {
        FileInputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(dst);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        in.close();
        out.close();
    }

    public interface MediaProgressListener {
        void onProgress(String msg);
    }

    public int downloadMissingMedia(File mediaDir, MediaProgressListener listener) {
        if (mHostKey == null || mHostKey.isEmpty() || mediaDir == null) return 0;
        int totalSaved = 0;
        try {
            if (!mediaDir.exists()) mediaDir.mkdirs();
            String msyncBase = mSyncBase.endsWith("/sync")
                    ? mSyncBase.substring(0, mSyncBase.length() - 5) + "/msync"
                    : mSyncBase + "/msync";

            // 1. Begin media sync session
            JSONObject beginResp = postMsyncJson(msyncBase + "/begin", new JSONObject(), null);
            JSONObject beginData = beginResp.has("data") ? beginResp.optJSONObject("data") : beginResp;
            if (beginData == null) return 0;
            String sk = beginData.optString("sk", "");
            if (sk.isEmpty()) return 0;

            // 2. Fetch media changes from lastUsn = 0
            java.util.List<String> toDownload = new java.util.ArrayList<String>();
            long lastUsn = 0;
            for (int page = 0; page < 40; page++) {
                JSONObject req = new JSONObject();
                req.put("lastUsn", lastUsn);
                JSONObject chResp = postMsyncJson(msyncBase + "/mediaChanges", req, sk);
                JSONArray arr = chResp.optJSONArray("data");
                if (arr == null || arr.length() == 0) break;
                long maxUsn = lastUsn;
                for (int i = 0; i < arr.length(); i++) {
                    JSONArray row = arr.optJSONArray(i);
                    if (row == null || row.length() < 3) continue;
                    String fname = row.optString(0, "");
                    long usn = row.optLong(1, 0);
                    if (usn > maxUsn) maxUsn = usn;
                    boolean deleted = row.isNull(2);
                    if (!deleted && !fname.isEmpty() && !new File(mediaDir, fname).exists()) {
                        toDownload.add(fname);
                    }
                }
                if (maxUsn <= lastUsn || arr.length() < 250) break;
                lastUsn = maxUsn;
            }

            if (toDownload.isEmpty()) return 0;

            // 3. Download in batches of 25
            for (int start = 0; start < toDownload.size(); start += 25) {
                int end = Math.min(toDownload.size(), start + 25);
                if (listener != null) {
                    listener.onProgress("Downloading media (" + (start + 1) + "/" + toDownload.size() + ")...");
                }
                JSONArray batch = new JSONArray();
                for (int i = start; i < end; i++) batch.put(toDownload.get(i));
                JSONObject dlReq = new JSONObject();
                dlReq.put("files", batch);
                totalSaved += downloadMediaZipBatch(msyncBase + "/downloadFiles", dlReq, sk, mediaDir);
            }
        } catch (Exception e) {
            Log.w(TAG, "Media sync skipped/error: " + e.getMessage());
        }
        return totalSaved;
    }

    private JSONObject postMsyncJson(String url, JSONObject payload, String sk) throws Exception {
        String boundary = "----AnkiMsync" + System.currentTimeMillis();
        HttpURLConnection conn = openConnection(url, "POST");
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        conn.setDoOutput(true);
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(60000);

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writeField(body, boundary, "k", mHostKey);
        writeField(body, boundary, "v", CLIENT_VER);
        writeField(body, boundary, "c", "1");
        if (sk != null && !sk.isEmpty()) {
            writeField(body, boundary, "s", sk);
        }
        byte[] gz = gzipBytes(payload.toString().getBytes("UTF-8"));
        writeFileField(body, boundary, "data", "data", gz);
        writeBoundaryEnd(body, boundary);

        byte[] reqBytes = body.toByteArray();
        conn.setFixedLengthStreamingMode(reqBytes.length);
        OutputStream os = conn.getOutputStream();
        os.write(reqBytes);
        os.flush();
        os.close();

        int code = conn.getResponseCode();
        if (code != 200) {
            String err = tryReadError(conn);
            conn.disconnect();
            throw new Exception("msync HTTP " + code + ": " + err);
        }
        String resp = readString(conn.getInputStream());
        conn.disconnect();
        return new JSONObject(resp);
    }

    private int downloadMediaZipBatch(String url, JSONObject payload, String sk, File mediaDir) throws Exception {
        String boundary = "----AnkiMsync" + System.currentTimeMillis();
        HttpURLConnection conn = openConnection(url, "POST");
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        conn.setDoOutput(true);
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(120000);

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writeField(body, boundary, "k", mHostKey);
        writeField(body, boundary, "v", CLIENT_VER);
        writeField(body, boundary, "c", "1");
        writeField(body, boundary, "s", sk);
        byte[] gz = gzipBytes(payload.toString().getBytes("UTF-8"));
        writeFileField(body, boundary, "data", "data", gz);
        writeBoundaryEnd(body, boundary);

        byte[] reqBytes = body.toByteArray();
        conn.setFixedLengthStreamingMode(reqBytes.length);
        OutputStream os = conn.getOutputStream();
        os.write(reqBytes);
        os.flush();
        os.close();

        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            return 0;
        }

        java.util.Map<String, byte[]> entries = new java.util.HashMap<String, byte[]>();
        JSONObject meta = null;
        java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(conn.getInputStream());
        java.util.zip.ZipEntry ze;
        byte[] buf = new byte[8192];
        while ((ze = zis.getNextEntry()) != null) {
            ByteArrayOutputStream eOut = new ByteArrayOutputStream();
            int n;
            while ((n = zis.read(buf)) != -1) eOut.write(buf, 0, n);
            zis.closeEntry();
            if ("_meta".equals(ze.getName())) {
                meta = new JSONObject(eOut.toString("UTF-8"));
            } else {
                entries.put(ze.getName(), eOut.toByteArray());
            }
        }
        zis.close();
        conn.disconnect();

        if (meta == null) return 0;
        int saved = 0;
        java.util.Iterator<String> keys = meta.keys();
        while (keys.hasNext()) {
            String idx = keys.next();
            String fname = meta.optString(idx, "");
            byte[] bytes = entries.get(idx);
            if (fname.isEmpty() || bytes == null) continue;
            File out = new File(mediaDir, new File(fname).getName());
            FileOutputStream fos = new FileOutputStream(out);
            fos.write(bytes);
            fos.close();
            saved++;
        }
        return saved;
    }

    public String getHostKey() { return mHostKey; }
    public void setHostKey(String hk) { mHostKey = hk; }
    public String getSyncBase() { return mSyncBase; }
}