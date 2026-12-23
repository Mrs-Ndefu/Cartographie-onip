package com.onip.cartoonip.data.network

import com.onip.cartoonip.data.model.ActiveRequest
import com.onip.cartoonip.data.model.AgentDto
import com.onip.cartoonip.data.model.AttendanceDay
import com.onip.cartoonip.data.model.Pointage
import com.onip.cartoonip.data.model.PointageRequest
import com.onip.cartoonip.data.model.ChangePasswordRequest
import com.onip.cartoonip.data.model.HouseholdSyncRequest
import com.onip.cartoonip.data.model.LatestAppDto
import com.onip.cartoonip.data.model.LoginRequest
import com.onip.cartoonip.data.model.LoginResponse
import com.onip.cartoonip.data.model.SiteSyncRequest
import com.onip.cartoonip.data.model.SyncResponse
import com.onip.cartoonip.data.model.TerritoryRequest
import com.onip.cartoonip.data.model.ZoneSiteOption
import okhttp3.MultipartBody
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

interface AuthApi {
    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequest): LoginResponse
}

interface AgentApi {
    @GET("api/me")
    suspend fun me(): AgentDto

    // Sites de la zone d'affectation de l'agent connecté (cf. ZoneSiteOption).
    @GET("api/me/zone-sites")
    suspend fun zoneSites(): List<ZoneSiteOption>

    @PUT("api/me/password")
    suspend fun changePassword(@Body request: ChangePasswordRequest): AgentDto

    @Multipart
    @POST("api/me/photo")
    suspend fun uploadPhoto(@Part file: MultipartBody.Part): AgentDto
}

interface HouseholdApi {
    @POST("api/households/sync")
    suspend fun sync(@Body request: HouseholdSyncRequest): SyncResponse

    // Remplace l'intégralité des photos du foyer en un seul envoi (jusqu'à MAX_HOUSEHOLD_PHOTOS)
    // — cf. SyncRepository.sync pour le pourquoi du "remplace tout" plutôt qu'un ajout.
    @Multipart
    @POST("api/households/{id}/photos")
    suspend fun uploadPhotos(@Path("id") id: String, @Part files: List<MultipartBody.Part>)
}

interface SiteApi {
    @POST("api/sites/sync")
    suspend fun sync(@Body request: SiteSyncRequest): SyncResponse
}

// Équipe du chef d'équipe connecté : ses agents, leurs quartiers, blocage.
interface TeamApi {
    @GET("api/team")
    suspend fun list(): List<AgentDto>

    @PUT("api/team/{id}/territory")
    suspend fun territory(@Path("id") id: String, @Body request: TerritoryRequest): AgentDto

    @PUT("api/team/{id}/active")
    suspend fun active(@Path("id") id: String, @Body request: ActiveRequest): AgentDto

    // Présences du jour (date AAAA-MM-JJ ; aujourd'hui si absente).
    @GET("api/team/attendance")
    suspend fun attendance(@Query("date") date: String?): AttendanceDay

    @PUT("api/team/attendance")
    suspend fun markAttendance(@Body day: AttendanceDay): AttendanceDay

    // Pointage du chef d'équipe lui-même (aujourd'hui).
    @GET("api/team/me/attendance")
    suspend fun pointage(): Pointage

    @POST("api/team/me/attendance")
    suspend fun pointer(@Body request: PointageRequest): Pointage
}

interface AppApi {
    @GET("api/app/latest")
    suspend fun latest(): LatestAppDto
}

class ApiServices(retrofit: Retrofit) {
    val auth: AuthApi by lazy { retrofit.create(AuthApi::class.java) }
    val households: HouseholdApi by lazy { retrofit.create(HouseholdApi::class.java) }
    val agent: AgentApi by lazy { retrofit.create(AgentApi::class.java) }
    val sites: SiteApi by lazy { retrofit.create(SiteApi::class.java) }
    val team: TeamApi by lazy { retrofit.create(TeamApi::class.java) }
    val app: AppApi by lazy { retrofit.create(AppApi::class.java) }
}
