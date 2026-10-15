package com.example.desklink.net;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Talks to the DeskLink server on the PC. Callbacks arrive on a background thread. */
public class DeskLinkClient {

    public static class ServerInfo {
        public final String name;
        public final int protocolVersion;

        public ServerInfo(String name, int protocolVersion) {
            this.name = name;
            this.protocolVersion = protocolVersion;
        }
    }

    public interface InfoCallback {
        void onSuccess(ServerInfo info);
        void onError(String message);
    }

    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build();

    /** Returns the in-flight call so the caller can cancel it, or null if the address is invalid. */
    public Call fetchInfo(String hostAndPort, InfoCallback callback) {
        HttpUrl url = HttpUrl.parse("http://" + hostAndPort + "/api/v1/info");
        if (url == null) {
            callback.onError("Invalid address");
            return null;
        }
        Call call = http.newCall(new Request.Builder().url(url).get().build());
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (call.isCanceled()) {
                    return;
                }
                callback.onError(describe(e));
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response r = response) {
                    if (!r.isSuccessful()) {
                        callback.onError("Server returned HTTP " + r.code());
                        return;
                    }
                    ResponseBody body = r.body();
                    if (body == null) {
                        callback.onError("Empty response from server");
                        return;
                    }
                    JSONObject json = new JSONObject(body.string());
                    callback.onSuccess(new ServerInfo(
                            json.getString("name"), json.getInt("protocolVersion")));
                } catch (IOException e) {
                    callback.onError(describe(e));
                } catch (JSONException e) {
                    callback.onError("Unexpected response. Is this a DeskLink server?");
                }
            }
        });
        return call;
    }

    private static String describe(IOException e) {
        if (e instanceof SocketTimeoutException) {
            return "Timed out. Check the address, the Wi-Fi network and the PC firewall.";
        }
        if (e instanceof ConnectException) {
            return "Could not connect. Is DeskLink running on the PC?";
        }
        if (e instanceof UnknownHostException) {
            return "Unknown host. Check the address.";
        }
        return "Network error: " + e.getMessage();
    }
}