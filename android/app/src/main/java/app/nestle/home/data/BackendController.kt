package app.nestle.home.data

import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable private data class Power(val on: Boolean)
@Serializable private data class Results(val results: List<PowerResult>)
@Serializable private data class ErrorBody(val error: String)
@Serializable private data class Action(val action: VacuumAction, val rooms: List<Int> = emptyList())

private interface BackendApi {
    @GET("v1/devices") suspend fun devices(@Query("refresh") refresh: Boolean?): DeviceSnapshot
    @POST("v1/devices/{id}/power") suspend fun setPower(@Path("id") id: String, @Body body: Power): Device
    @POST("v1/power") suspend fun setAll(@Body body: Power): Results
    @GET("v1/usage") suspend fun usage(): ApiUsage
    @GET("v1/diagnostics") suspend fun diagnostics(): Diagnostics
    @GET("v1/vacuum") suspend fun vacuum(): Vacuum
    @POST("v1/vacuum") suspend fun vacuumAction(@Body body: Action): Vacuum
}

private class UnusableToken : IOException()

private val json = Json { ignoreUnknownKeys = true }

/** Controls the plugs through the Nestle backend, which holds the Tuya credentials. */
class BackendController(
    baseUrl: String,
    token: () -> String,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) : DeviceController {
    private val api: BackendApi

    init {
        val accessToken by lazy(token)
        val client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            // The backend may be retrying Tuya, or switching several plugs in turn.
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(false)
            .addInterceptor { chain ->
                // OkHttp crashes the app on a header it can't send, so turn that into an IOException.
                if (accessToken.any { it !in ' '..'~' }) throw UnusableToken()
                chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer $accessToken").build())
            }
            .build()
        api = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(BackendApi::class.java)
    }

    override suspend fun devices(forceRefresh: Boolean) = read { api.devices(true.takeIf { forceRefresh }) }
    override suspend fun usage() = read { api.usage() }
    override suspend fun diagnostics() = read { api.diagnostics() }

    override suspend fun vacuum() = try {
        read { api.vacuum() }
    } catch (e: ControllerException) {
        // A backend from before vacuum support has no such route.
        if ((e.cause as? HttpException)?.code() != 404) throw e
        Vacuum(configured = false)
    }

    // Commands are not repeated from here: a late duplicate could undo a newer tap.
    override suspend fun setPower(id: String, on: Boolean) = call { api.setPower(id, Power(on)) }
    override suspend fun setAll(on: Boolean) = call { api.setAll(Power(on)).results }
    override suspend fun vacuumAction(action: VacuumAction, rooms: List<Int>) = call { api.vacuumAction(Action(action, rooms)) }

    /** A read is safe to repeat, so back off and retry when the network drops it. */
    private suspend fun <T> read(block: suspend () -> T): T = call {
        var wait = 500L
        repeat(2) {
            try {
                return@call block()
            } catch (e: IOException) {
                if (e is UnusableToken) throw e
                pause(wait)
                wait *= 2
            }
        }
        block()
    }

    private suspend fun <T> call(block: suspend () -> T): T = try {
        block()
    } catch (e: HttpException) {
        val message = when (e.code()) {
            401 -> "The backend did not accept the access token. Check it in Settings."
            else -> e.response()?.errorBody()?.string()
                ?.let { runCatching { json.decodeFromString<ErrorBody>(it).error }.getOrNull() }
                ?: "The backend answered with error ${e.code()}."
        }
        throw ControllerException(message, e)
    } catch (e: UnusableToken) {
        throw ControllerException("The access token has characters that can't be sent. Enter it again in Settings.", e)
    } catch (e: IOException) {
        throw ControllerException("Can't reach the backend. Check Wi-Fi and that the backend is running.", e)
    } catch (e: SerializationException) {
        throw ControllerException("The backend sent an unexpected reply. Check its address in Settings.", e)
    }
}

/** Stands in until a usable backend address has been saved. */
object NotConfiguredController : DeviceController {
    private fun fail(): Nothing = throw ControllerException("Add the backend address and access token in Settings.")
    override suspend fun devices(forceRefresh: Boolean) = fail()
    override suspend fun setPower(id: String, on: Boolean) = fail()
    override suspend fun setAll(on: Boolean) = fail()
    override suspend fun usage() = fail()
    override suspend fun diagnostics() = fail()
    override suspend fun vacuum() = fail()
    override suspend fun vacuumAction(action: VacuumAction, rooms: List<Int>) = fail()
}
