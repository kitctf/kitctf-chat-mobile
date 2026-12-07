# Android feature coverage

This checklist records the requested KITCTF Chat behaviors and the regression cases still needed. It follows the latest decision when a behavior changed during development. The emulator and dev VM commands are in [Automated tests](README.md#automated-tests).

## Connection, accounts and settings

| Requested behavior | Automated coverage and remaining cases |
| --- | --- |
| Native Compose app with KITCTF branding, compact chat layout, readable colors in light and dark mode, and accessible navigation | The instrumentation suite drives the native app. Add visual checks for light and dark colors, compact spacing, icons and focus order, plus TalkBack checks. |
| Connect to the patched server, sign in through the mock IdP, consume the HTML callback and show joined channels | `DevSsoUiTest` verifies the sign-in and channel list. Add invalid address, rejected login, cancel, expiry, server switching and claim-based membership cases. |
| Show the channel list and DM avatars immediately from local cache on restart | Add cold-start cases with the server unavailable and a previously cached workspace. |
| Upgrade the public app in place, import its session and remove the old data after successful migration | `LegacySessionTest` covers migration filtering and cleanup rules. Signed upgrade, existing-account migration, and production SSO need an authorized physical-device run. |
| Dedicated Settings page for links, notification settings, Firebase re-registration, version and prominent sign-out. Pull to refresh replaces refresh menu actions | `WorkspaceUiTest` checks Settings and return navigation. `AccountAndShareUiTest` checks re-registration feedback, the displayed version and local sign-out cleanup. Add system intents, successful Firebase registration, pull-to-refresh and menu placement. |

## Channels, people and search

| Requested behavior | Automated coverage and remaining cases |
| --- | --- |
| Compact one-line channel and DM rows, separate tabs, and horizontal swipe anywhere in normal list use | `DiscoveryUiTest` swipes from Channels to Direct messages. Add reverse swipe, row density and scroll-position restoration. |
| Use server categories and support collapse, mute, favourites and drag between categories. Open the context menu at the finger. Rearrange using an immediate handle or a long press on the whole row. Offer alphabetical, latest and manual sorting, with local reverse order for the first two | `WorkspaceUiTest` checks a handle drag and the saved request. `SidebarOrganizationUiTest` verifies favourite and mute requests. `SidebarTest`, `SidebarReorderTest` and `ChannelOrderTest` cover policy and cross-category mapping. Add UI checks for the other gestures, cross-category save and reload, menu placement, collapse and sort controls. |
| Combined channel and message search with debounced typing, joined and joinable channels, archived read-only channels below results, exact-post and thread-reply navigation, and recent mentions | `DiscoveryUiTest` exercises combined results, empty results, opening a message and Recent mentions. `ChannelSearchTest` and `TextQueriesTest` cover search logic. Add timing and stale-result checks, archived rows, result pagination, opening a thread reply and returning to the same results. |
| Browse or join public channels, find a person to start a DM, show channel info, and open profile cards from names, avatars and @mentions | `DiscoveryUiTest` opens Browse channels and the DM picker. `MessageContentUiTest` covers channel members, pinned-post navigation and a profile opened from a reaction. Add joining, starting a DM and opening profiles from an @mention. |

## Conversations, composer and content

| Requested behavior | Automated coverage and remaining cases |
| --- | --- |
| Send messages and replies, edit own messages in the composer, delete after confirmation, and keep the keyboard open with a stable timeline on send | `WorkspaceUiTest` checks send and its request. `ConversationActionsUiTest` covers editing through the composer and opening a thread. Add delete, reply submission, keyboard visibility on send, send failure and retry. |
| Quote by swiping a row left to right, tap anywhere on it to open the thread, and expose Quote to accessibility. Keep Reply in thread, Quote and Select text out of the long-press menu | `ConversationActionsUiTest` drives swipe, tap and the slim menu. `MessageQuoteTest` covers links and serialization. Add the accessibility action, row-edge targets and quote submission. |
| Keep autocomplete with spellcheck enabled. Filter mentions without flashing or overlapping the composer. Show custom emoji and categories in a steady-height picker. Suggest server slash commands. Confirm channel-wide mentions with the member and time zone counts | `ComposerUiTest` verifies server mention insertion and the channel-wide confirmation, including the counts, cancel and confirm. `TextQueriesTest` covers query parsing. Add keyboard spellcheck and suggestion layout, emoji and slash-command tests. |
| Compact grouped bubbles, calm mentions, large emoji-only posts, Markdown and copyable code, quoted message links with smooth scrolling, inline pictures and server link previews | `EmojiOnlyTest` and `MessageQuoteTest` cover logic. Add rendering, tap and copy checks, grouped bubble and reaction layout, linked-post focus, and image and link preview behavior. |
| Show reaction pills on the bubble. Hold a reaction to see names in a steady-size sheet that can expand. Opening a message sheet hides the keyboard without reopening it. Touching a scrolling list to stop it must not also open the long-press menu | `MessageContentUiTest` long-presses a reaction and verifies the list of people. Add reaction submission, sheet geometry, keyboard and scroll gesture checks. |
| Render Giphy and other integration cards with actions and menus. Verify Send, Shuffle, Cancel, and the web fallback for unsupported plugin forms | `MessageContentUiTest` checks card buttons and the Shuffle request payload. `DevSsoUiTest` checks real Cancel and Send against mock Giphy. Add a visual check that Shuffle changes the preview, integration menus, and the error and fallback paths. |
| Load complete history without duplicates, auto-follow live posts only when at the bottom, reconcile edits and deletions after reconnect, and persist drafts and pending sends per account across restart | Add paginated histories, websocket events, reconnect and restart tests. |

## Unread activity and notifications

| Requested behavior | Automated coverage and remaining cases |
| --- | --- |
| Followed-thread inbox with All and Unread filters, mark all read, and clear phantom markers for inaccessible replies | `WorkspaceUiTest` covers both empty filters. Add populated inbox, real mark-all requests and phantom unread recovery. |
| Open unread channels and threads at the first unread item. Keep them unread while paused above the latest item. Mark them read on returning to the bottom. Let users mark a specific item unread and signal unread activity behind the back arrow | `UnreadUiTest` and `ThreadNotificationUiTest` verify the unread marker on notification entry. Add direct-open and read-ack assertions for both channel and thread scrolling, mark unread and the back-arrow indicator. |
| Slack-like Catch up for channels and followed threads. Swipe left to keep unread and right to mark read. Show blue and green cues in the upper corners and render a scrollable conversation with new messages highlighted. Tap a message or Open to jump into the conversation | `UnreadUiTest` exercises both swipe directions and the saved read state. `CatchUpTest` covers selection logic. Add followed-thread cards, tap targets, scroll and visual cues. |
| Push from the Mattermost Firebase project, show KITCTF notification icon, group notifications, reply and mark read from the shade, and open at the first unread after process death or grouped notifications | `PushMessageTest` covers payload logic. `UnreadUiTest` and `ThreadNotificationUiTest` cover cold Activity launch into a channel and a thread, including a thread notification for a later reply. Add process-death and notification grouping, shade actions, and actual delivery on an authorized device. |

## Attachments, media and sharing

| Requested behavior | Automated coverage and remaining cases |
| --- | --- |
| Attach recent photos, camera shots, gallery media and files through a sheet. Show determinate upload progress and use the server's signed-in size limit | `MediaUiTest` checks the attachment source sheet. Add picker handoff, upload progress and bytes, limits, and error recovery. |
| Tile multiple images with thumbnails, open the selected image, show its position and conversation context, support tap to hide controls, double tap to zoom, pinch and pan, upright EXIF photos, vertical drag with a fade, and restore status bars on return. Play videos | `MediaUiTest` covers image overflow, paging, control visibility, dismissal and double-tap zoom, plus pinch zoom locking gallery paging until zoom resets. `GalleryTest` covers tiling. Add image pan, EXIF, thumbnails, caption details, video and status bars. |
| Open downloaded files in their viewer, save copies, switch to Show in Files once saved, order Downloads by newest, keep saved state after restart and detect deleted copies on return | `DownloadsTest` checks file names and paths. `MediaUiTest` exercises a failed download. Add a successful save, reopening, deletion and system file handoff. |
| Show determinate download progress and allow cancel. Keep progress while navigating and show a top-bar download indicator with the source channel and a jump to the message | Add delayed-stream tests for cancellation, navigation, progress restoration and the Downloads sheet. |
| Open chat links at the target, accept shared text and files, and pin the destination banner during scroll | `AccountAndShareUiTest` launches an Android text share and verifies the selected conversation receives a draft. Add chat links, shared files and keeping the banner visible while scrolling. |

## Calls and distribution

| Requested behavior | Automated coverage and remaining cases |
| --- | --- |
| Voice Calls in channels and DMs with a polished call screen, participant state, mute, routing, hand raise, background controls and leave. Keep the dev VM compatible with the plugin | `CallsUiTest` verifies channel start confirmation and `CallsTest` checks roster state. `DevSsoUiTest` joins a real bot call, verifies sent and received audio packets, exercises hand controls and hangs up from the chat bar. Add DM ringing, permission-denied and audio routing cases, and background notification actions. |
| Production APK keeps the existing app ID and update path. Debug and dev builds coexist, with distinct IDs, signing and branding. Preserve release version ordering and Obtainium-compatible GitHub artifacts | Build and signing are workflow concerns. Verify package IDs, monotonic versioning and signing in release jobs. Physical-device upgrade is required for the migration claim. |
| Remove APK install intent and permission | `InstalledAppTest` verifies the merged test app omits the package installation permission. Add the same check to the release artifact validation. |
| Keep the local patched VM reproducible with a mock IdP and without production credentials. Keep build artifacts, caches and private data out of source control and pin CI actions | The SSO integration exercises the patched VM. Build reproducibility, Git ignore rules and workflow pinning are repository checks. |
