package chat.simplex.common.model

import chat.simplex.common.views.helpers.DBMigrationResult
import chat.simplex.common.views.onboarding.OnboardingStage
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.time.Duration.Companion.minutes

/**
 * bubuLand: mode uji UI untuk build debug (local.properties: ui_preview=true).
 *
 * Core Haskell tetap dimuat (fungsi murni seperti markdown dan validasi nama tetap jalan), tapi tidak ada
 * database dan koneksi server. Semua perintah [ChatController.sendCmd] dijawab di sini dengan data palsu.
 * Setiap app dibuka, alur dimulai lagi dari layar onboarding pertama sampai ke daftar chat.
 */
var uiPreviewMode: Boolean = false

object UiPreview {
  private var user: User? = null
  private var nextItemId = 1000L
  private val chats = mutableListOf<Chat>()

  private val userRef: UserRef?
    get() = user?.let { UserRef(it.userId, it.localDisplayName, it.activeUser, it.showNtfs) }

  /** Dipanggil saat app start, menggantikan initChatController. */
  fun start(chatModel: ChatModel) {
    user = null
    chats.clear()
    chatModel.controller.appPrefs.onboardingStage.set(OnboardingStage.Step1_SimpleXInfo)
    chatModel.currentUser.value = null
    chatModel.users.clear()
    chatModel.chatDbEncrypted.value = false
    chatModel.chatDbStatus.value = DBMigrationResult.OK
    chatModel.localUserCreated.value = false
    chatModel.conditions.value = conditions
  }

  private val conditions: ServerOperatorConditionsDetail
    get() = ServerOperatorConditionsDetail(
      serverOperators = listOf(
        ServerOperator.sampleData1.copy(enabled = false),
        ServerOperator.sampleData1.copy(
          operatorId = 2, operatorTag = OperatorTag.Flux, tradeName = "Flux", legalName = "InFlux Technologies Limited",
          serverDomains = listOf("simplexonflux.com"), enabled = false
        ),
      ),
      currentConditions = UsageConditionsDetail.sampleData,
      conditionsAction = null
    )

  fun respond(rhId: Long?, cmd: CC): API {
    val res: CR? = when (cmd) {
      is CC.ShowActiveUser -> user?.let { CR.ActiveUser(it) }
      is CC.CreateActiveUser -> {
        val p = cmd.profile ?: Profile("user", "", null)
        val u = User.sampleData.copy(localDisplayName = p.displayName, profile = p.toLocalProfile(1))
        user = u
        if (chats.isEmpty()) chats.addAll(sampleChats())
        CR.ActiveUser(u)
      }
      is CC.ListUsers -> CR.UsersList(user?.let { listOf(UserInfo(it, 0)) } ?: emptyList())
      is CC.CheckChatRunning -> CR.ChatStopped()
      is CC.StartChat -> CR.ChatStarted()
      is CC.ApiGetChats -> userRef?.let { CR.ApiChats(it, chats.map { c -> c.copy(chatItems = c.chatItems.takeLast(1)) }) }
      is CC.ApiGetChat -> {
        val chat = chats.firstOrNull { it.chatInfo.chatType == cmd.type && it.chatInfo.apiId == cmd.id }
        val ref = userRef
        if (chat == null || ref == null) null
        else {
          val p = cmd.pagination
          val items = if (p is ChatPagination.Initial || p is ChatPagination.Last) chat.chatItems else emptyList()
          CR.ApiChat(ref, chat.copy(chatItems = items, chatStats = Chat.ChatStats()))
        }
      }
      is CC.ApiGetChatTags -> userRef?.let { CR.ChatTags(it, emptyList()) }
      is CC.ApiGetChatContentTypes -> CR.ChatContentTypes(emptyList())
      is CC.APIGetChatItemTTL -> userRef?.let { CR.ChatItemTTL(it, null) }
      is CC.ApiShowMyAddress -> return API.Error(rhId, ChatError.ChatErrorStore(StoreError.UserContactLinkNotFound))
      is CC.ApiGetServerOperators, is CC.ApiSetServerOperators, is CC.ApiAcceptConditions -> CR.ServerOperatorConditions(conditions)
      is CC.ApiSendMessages -> sendMessages(cmd)
      else -> CR.CmdOk(userRef)
    }
    return API.Result(rhId, res ?: CR.CmdOk(userRef))
  }

  private fun sendMessages(cmd: CC.ApiSendMessages): CR? {
    val ref = userRef ?: return null
    val idx = chats.indexOfFirst { it.chatInfo.chatType == cmd.type && it.chatInfo.apiId == cmd.id }
    if (idx < 0) return null
    val chat = chats[idx]
    val dir = if (chat.chatInfo is ChatInfo.Group) CIDirection.GroupSnd() else CIDirection.DirectSnd()
    val items = cmd.composedMessages.map { m ->
      val item = ChatItem.getSampleData(
        id = nextItemId++, dir = dir, text = m.msgContent.text, status = CIStatus.SndSent(SndCIStatusProgress.Complete)
      ).copy(content = CIContent.SndMsgContent(m.msgContent))
      AChatItem(chat.chatInfo, item)
    }
    chats[idx] = chat.copy(chatItems = chat.chatItems + items.map { it.chatItem })
    return CR.NewChatItems(ref, items)
  }

  private fun sampleChats(): List<Chat> {
    val now = Clock.System.now()
    fun contact(id: Long, name: String, fullName: String) = Contact.sampleData.copy(
      contactId = id, localDisplayName = name,
      profile = LocalProfile.sampleData.copy(profileId = id, displayName = name, fullName = fullName),
      chatTs = now
    )
    fun snd(at: Instant, text: String, dir: CIDirection = CIDirection.DirectSnd()) =
      ChatItem.getSampleData(id = nextItemId++, dir = dir, ts = at, text = text, status = CIStatus.SndSent(SndCIStatusProgress.Complete))
    fun rcv(at: Instant, text: String, dir: CIDirection = CIDirection.DirectRcv()) =
      ChatItem.getSampleData(id = nextItemId++, dir = dir, ts = at, text = text, status = CIStatus.RcvRead())
        .copy(content = CIContent.RcvMsgContent(MsgContent.MCText(text)))

    val budi = ChatInfo.Direct(contact(11, "budi", "Budi Santoso"))
    val sari = ChatInfo.Direct(contact(12, "sari", "Sari Wulandari"))
    val member = GroupMember.sampleData.copy(
      groupMemberId = 21, groupId = 31, memberId = "dewi", localDisplayName = "dewi",
      memberProfile = LocalProfile.sampleData.copy(profileId = 21, displayName = "dewi", fullName = "Dewi")
    )
    val group = ChatInfo.Group(
      GroupInfo.sampleData.copy(
        groupId = 31, localDisplayName = "keluarga",
        groupProfile = GroupProfile.sampleData.copy(displayName = "keluarga", fullName = "Grup Keluarga"),
        chatTs = now
      ),
      groupChatScope = null
    )
    return listOf(
      Chat(null, budi, listOf(
        rcv(now - 50.minutes, "Halo! Sudah coba bubuLand?"),
        snd(now - 48.minutes, "Sudah, ini lagi uji tampilan chat."),
        rcv(now - 45.minutes, "Mantap. Coba kirim pesan *tebal*, _miring_, dan link https://example.com"),
        snd(now - 40.minutes, "Siap 👍"),
        rcv(now - 5.minutes, "Nanti kabari hasilnya ya"),
      ), Chat.ChatStats(unreadCount = 1)),
      Chat(null, group, listOf(
        rcv(now - 30.minutes, "Besok kumpul jam berapa?", CIDirection.GroupRcv(member)),
        snd(now - 25.minutes, "Jam 7 malam di rumah", CIDirection.GroupSnd()),
        rcv(now - 20.minutes, "Oke, aku bawa makanan", CIDirection.GroupRcv(member)),
      ), Chat.ChatStats(unreadCount = 2)),
      Chat(null, sari, listOf(
        snd(now - 120.minutes, "Terima kasih!"),
        rcv(now - 110.minutes, "Sama-sama 😊"),
      )),
    )
  }
}
