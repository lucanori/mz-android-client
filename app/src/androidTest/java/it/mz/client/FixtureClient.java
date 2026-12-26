package it.mz.client;

import it.mz.client.core.MemorySessionStore;
import it.mz.client.core.MzClient;
import it.mz.client.core.SiteCookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

/** Test-only bridge to the Kotlin-internal HTTP fixture constructor. */
public final class FixtureClient {
    private FixtureClient() {}

    public static MzClient create(HttpUrl origin, OkHttpClient transport) {
        return new MzClient(origin, new SiteCookieJar(origin, new MemorySessionStore()), transport);
    }
}
