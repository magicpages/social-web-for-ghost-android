package co.magicpages.socialweb.di

import co.magicpages.socialweb.BuildConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.SendCountExceedException
import io.ktor.client.plugins.UserAgent
import java.io.IOException
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.Interceptor

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun json(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    @Provides
    @Singleton
    fun httpClient(interceptors: Set<@JvmSuppressWildcards Interceptor>): HttpClient = HttpClient(OkHttp) {
        engine { for (interceptor in interceptors) addInterceptor(interceptor) }
        socialWebDefaults()
    }
}

/** The app client's setup apart from its engine, so tests can run the same setup on a mock engine. */
internal fun HttpClientConfig<*>.socialWebDefaults() {
    expectSuccess = false
    install(UserAgent) { agent = "SocialWebForGhost-Android/${BuildConfig.VERSION_NAME}" }
    install(HttpTimeout) {
        connectTimeoutMillis = 15_000
        requestTimeoutMillis = 30_000
    }
    // Ktor ends a redirect loop with SendCountExceedException, an IllegalStateException. The clients
    // only catch IOException, so in 1.2.0 the exception crashed the app. Rethrown as an IOException,
    // the loop counts as an unreachable server.
    HttpResponseValidator {
        handleResponseExceptionWithRequest { cause, _ ->
            if (cause is SendCountExceedException) throw IOException(cause.message, cause)
        }
    }
}
