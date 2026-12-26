package it.mz.client.core

import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException as NetworkProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

/** Conservative, reader GET-only retry classifier. A Retry-After header (even
 * a date or unrecognized value) always wins over opportunistic retries. */
internal fun readerFailureCanRetry(error:Throwable):Boolean {
    if(error is SiteException)return error.status in setOf(408,502,503,504)&&!error.hasRetryAfter
    if(error !is IOException)return false
    val causes=generateSequence(error as Throwable?){it.cause}.take(12).toList()
    if(causes.any{it is SSLException||it is CertificateException||it is NetworkProtocolException||it is UnknownServiceException||it is SecurityException})return false
    return causes.any{it is SocketTimeoutException||it is SocketException||it is UnknownHostException||it is EOFException||
        (it is InterruptedIOException&&it.message.equals("timeout",ignoreCase=true))}
}
