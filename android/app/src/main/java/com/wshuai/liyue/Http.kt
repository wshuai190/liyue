package com.wshuai.liyue

import okhttp3.OkHttpClient

/** The client all others are made from with `newBuilder()`, so that they share connections, threads and certificates. */
internal object Http {
    val base: OkHttpClient by lazy { OkHttpClient() }
}
