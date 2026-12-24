package com.niutrip.app.data.remote

import okhttp3.MultipartBody
import retrofit2.Response
import retrofit2.http.*

@kotlinx.serialization.Serializable
data class AppNotice(val id: Long, val title: String, val body: String)

interface ApiService {
    @POST("user/reports/") suspend fun report(@Body body: ReportIn): DetailOut
    @POST("user/blocks/") suspend fun block(@Body body: BlockIn)
    @GET("user/blocks/") suspend fun blocks(): List<UserDto>
    @DELETE("user/blocks/{id}/") suspend fun unblock(@Path("id") id: String)
    @POST("user/account-deletion/") suspend fun deleteAccount(
        @Header("Authorization") auth: String, @Header("X-Deletion-Request-ID") requestId: String,
        @Body body: DeleteAccountIn)

    @POST("auth/register/") suspend fun register(@Body body: RegisterIn): LoginOut
    @POST("auth/email-code/") suspend fun sendEmailCode(@Body body: EmailCodeIn): VerificationCodeOut
    @POST("auth/sms-code/") suspend fun sendSmsCode(@Body body: SmsCodeIn): VerificationCodeOut
    @POST("auth/sms-login/") suspend fun smsLogin(@Body body: SmsLoginIn): LoginOut
    @POST("auth/login/") suspend fun login(@Body body: LoginIn): LoginOut
    @POST("user/client-activity/") suspend fun reportActivity()
    @POST("user/notices/claim/") suspend fun claimNotice(@Header("Authorization") auth: String): Response<AppNotice>
    @GET("user/profile/") suspend fun profile(): UserDto
    @PUT("user/profile/") suspend fun updateProfile(@Body body: ProfileUpdateIn): UserDto
    @PUT("user/password/") suspend fun changePassword(@Body body: PasswordIn): DetailOut
    @GET("user/bindings/") suspend fun bindings(): UserDto
    @PUT("user/bindings/") suspend fun updateBindings(@Body body: BindingsIn): UserDto
    @Multipart @POST("upload/image") suspend fun upload(@Part image: MultipartBody.Part): UploadOut
    @GET("tracks/") suspend fun tracks(@Query("scope") scope: String = "mine"): List<TrackDto>
    @POST("tracks/") suspend fun createTrack(@Body body: TrackCreateIn): TrackDto
    @GET("tracks/{trackId}/") suspend fun track(
        @Path("trackId") id: String,
        @Query("record_view") recordView: Boolean = false,
    ): TrackDto
    @GET("tracks/{trackId}/overview/") suspend fun trackOverview(
        @Path("trackId") id: String,
        @Query("record_view") recordView: Boolean = false,
    ): TrackOverviewDto
    @PATCH("tracks/{trackId}/") suspend fun patchTrack(@Path("trackId") id: String, @Body body: TrackPatchIn): TrackDto
    @Multipart @PUT("tracks/{trackId}/cover/") suspend fun updateTrackCover(@Path("trackId") id: String, @Part image: MultipartBody.Part): TrackDto
    @DELETE("tracks/{trackId}/") suspend fun deleteTrack(@Path("trackId") id: String)
    @DELETE("tracks/{trackId}/received-share/") suspend fun deleteReceivedShare(@Path("trackId") id: String)
    @POST("tracks/{trackId}/points/") suspend fun postPoints(@Path("trackId") id: String, @Body body: PointsIn): PostPointsOut
    @GET("tracks/{trackId}/points/") suspend fun points(@Path("trackId") id: String, @Query("page") page: Int = 1): PointsPage
    @GET("tracks/{trackId}/points/") suspend fun pointsLargePage(
        @Path("trackId") id: String,
        @Query("page") page: Int = 1,
        @Query("page_size") pageSize: Int = 1000,
    ): PointsPage
    /** 视口 LOD 局部拉点：bbox=minLng,minLat,maxLng,maxLat，不分页。 */
    @GET("tracks/{trackId}/points/") suspend fun pointsInBbox(
        @Path("trackId") id: String,
        @Query("bbox") bbox: String,
    ): BboxPointsDto
    @GET("tracks/{trackId}/point-changes/") suspend fun pointChanges(
        @Path("trackId") id: String,
        @Query("cursor") cursor: String? = null,
    ): PointChangesDto
    @PATCH("tracks/{trackId}/points/{pointId}/") suspend fun patchPoint(@Path("trackId") trackId: String, @Path("pointId") pointId: String, @Body body: PointPatchIn): PointDto
    @PATCH("tracks/{trackId}/share-annotations/") suspend fun patchShareAnnotations(
        @Path("trackId") trackId: String, @Body body: ShareAnnotationsIn,
    ): ShareAnnotationsOut
    @DELETE("tracks/{trackId}/points/{pointId}/") suspend fun deletePoint(@Path("trackId") trackId: String, @Path("pointId") pointId: String)
    @POST("tracks/{trackId}/appeal/") suspend fun appealShare(@Path("trackId") id: String, @Body body: AppealIn)
    @POST("tracks/{trackId}/share/") suspend fun share(@Path("trackId") id: String, @Body body: ShareIn): ShareOut
    @DELETE("tracks/{trackId}/share/") suspend fun revokeShare(@Path("trackId") id: String): Response<Unit>
    @GET("share/{token}/inspect/") suspend fun inspectShare(@Path("token") token: String): ShareInspectOut
    @GET("share/{token}/") suspend fun shareView(@Path("token") token: String): ShareDataDto
    @POST("share/{token}/save/") suspend fun shareSave(@Path("token") token: String): ShareDataDto
    /** 分享页视口 LOD 局部细点（结构同 shareView 的 days）。 */
    @GET("share/{token}/points/") suspend fun sharePoints(
        @Path("token") token: String,
        @Query("bbox") bbox: String,
    ): SharePointsDto
}
