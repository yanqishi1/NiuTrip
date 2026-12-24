package com.niutrip.app.data.remote

import okhttp3.MultipartBody
import retrofit2.Response

/** 测试基座：默认全部 TODO，测试里只 override 用到的方法。 */
open class StubApi : ApiService {
    override suspend fun report(body: ReportIn): DetailOut = TODO()
    override suspend fun block(body: BlockIn): Unit = TODO()
    override suspend fun blocks(): List<UserDto> = TODO()
    override suspend fun unblock(id: String): Unit = TODO()
    override suspend fun deleteAccount(auth: String, requestId: String, body: DeleteAccountIn): Unit = TODO()
    override suspend fun register(body: RegisterIn): LoginOut = TODO()
    override suspend fun sendEmailCode(body: EmailCodeIn): VerificationCodeOut = TODO()
    override suspend fun sendSmsCode(body: SmsCodeIn): VerificationCodeOut = TODO()
    override suspend fun smsLogin(body: SmsLoginIn): LoginOut = TODO()
    override suspend fun login(body: LoginIn): LoginOut = TODO()
    override suspend fun reportActivity(): Unit = TODO()
    override suspend fun claimNotice(auth: String): Response<AppNotice> = TODO()
    override suspend fun profile(): UserDto = TODO()
    override suspend fun updateProfile(body: ProfileUpdateIn): UserDto = TODO()
    override suspend fun changePassword(body: PasswordIn): DetailOut = TODO()
    override suspend fun bindings(): UserDto = TODO()
    override suspend fun updateBindings(body: BindingsIn): UserDto = TODO()
    override suspend fun upload(image: MultipartBody.Part): UploadOut = TODO()
    override suspend fun tracks(scope: String): List<TrackDto> = TODO()
    override suspend fun createTrack(body: TrackCreateIn): TrackDto = TODO()
    override suspend fun track(id: String, recordView: Boolean): TrackDto = TODO()
    override suspend fun trackOverview(id: String, recordView: Boolean): TrackOverviewDto =
        throw ApiException(404, "Overview unavailable")
    override suspend fun patchTrack(id: String, body: TrackPatchIn): TrackDto = TODO()
    override suspend fun updateTrackCover(id: String, image: MultipartBody.Part): TrackDto = TODO()
    override suspend fun deleteTrack(id: String): Unit = TODO()
    override suspend fun deleteReceivedShare(id: String): Unit = TODO()
    override suspend fun postPoints(id: String, body: PointsIn): PostPointsOut = TODO()
    override suspend fun points(id: String, page: Int): PointsPage = TODO()
    override suspend fun pointsLargePage(id: String, page: Int, pageSize: Int): PointsPage =
        points(id, page)
    override suspend fun pointChanges(id: String, cursor: String?): PointChangesDto =
        throw ApiException(404, "Point changes unavailable")
    override suspend fun patchPoint(trackId: String, pointId: String, body: PointPatchIn): PointDto = TODO()
    override suspend fun patchShareAnnotations(trackId: String, body: ShareAnnotationsIn): ShareAnnotationsOut = TODO()
    override suspend fun deletePoint(trackId: String, pointId: String): Unit = TODO()
    override suspend fun appealShare(id: String, body: AppealIn): Unit = TODO()
    override suspend fun share(id: String, body: ShareIn): ShareOut = TODO()
    override suspend fun revokeShare(id: String): Response<Unit> = TODO()
    override suspend fun inspectShare(token: String): ShareInspectOut = TODO()
    override suspend fun pointsInBbox(id: String, bbox: String): BboxPointsDto = TODO()
    override suspend fun shareView(token: String): ShareDataDto = TODO()
    override suspend fun shareSave(token: String): ShareDataDto = TODO()
    override suspend fun sharePoints(token: String, bbox: String): SharePointsDto = TODO()
}
