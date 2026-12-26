# Salut releases

## Unreleased

## 1.21.0 - 2026-12-26

- **Private phone builds:** Search and filter compact build rows, expand them for details and installation, and track or cancel downloads above the list.
- **Phone video descriptions:** The close icon aligns with the first title line and stays visible in light and dark themes without a dark circle.
- **Phone playback:** Stop decoding hidden video when the player is in the background and the in-app mini-player is inactive.
- **Phone channels:** Browse videos, streams and playlists in dedicated tabs. Live broadcasts and recordings share the Streams tab. Individual playlists open from a single list instead of taking up separate tabs.
- **Phone subscriptions:** The first check sets a baseline. The red dot now tracks a new video at the top of the feed and disappears if it goes away. Tapping Subscriptions always requests a fresh page.

- **Mini-player:** The pause and close icons now use the same line thickness.
- **Live playback:** The phone player keeps an available HLS stream when checking for DASH triggers a sign-in prompt.

- **Phone feedback:** Review or copy up to 40 recent actions from memory. Repeats share one line. Bug reports can include this list separately from your steps to reproduce the error.

- **Playback:** Switching between the player and mini-player avoids released video surfaces. Autoplay checks the current stream formats, bandwidth estimates follow network changes, and live streams ignore stale or duplicate windows.
- **Watch history:** Autoplay saves progress in order, drops pending updates from previous accounts and respects videos marked complete online.
- **Downloads:** Resuming checks that the server returned the requested bytes before appending data.

- **Phone notices:** Watch later result notices keep their final anchor gap when the message and Undo action change their size.
- **Private phone builds only:** Approved testers can link a device, receive build notifications and install verified APKs. Public builds omit the test channel and stop its scheduled checks after an upgrade.

## 1.20.0 - 2026-12-12

- **Phone playlists:** Watch later and other playlist headers use a solid theme background behind the cover mosaic. Video rows show the channel separately, with views and publication date below.

- **Phone video cards:** Home cards that arrive with a compact subtitle now show the channel on its own line, with views and age below. Cards hide missing fields and keep live, upcoming, and download status distinct.

- **Phone Account menu:** Tap Donate below Settings to open the project's PayPal page in your browser or the PayPal app.

- **Phone video cards:** Full-size cards show a two-line title above the channel, details, and the existing quick actions. Tap the title to play or the channel avatar or name to open the channel when available. A small play outline marks view counts, and screen readers still announce views. Live cards retain their watching count.

- **Phone video descriptions:** Open a scrollable details panel beneath the video to see the channel, available stats, and description while playback continues. Long descriptions start with a preview that adapts to line wrapping and paragraph breaks, with YouTube emphasis, links, and timestamps preserved in both views. Tap a hashtag to search for it across Salut. The watch subtitle separates metrics with spaces. Close the panel to return to the same spot on the watch page. Shortened descriptions fade into the card above the disclosure. Expanded descriptions keep the same wrapping, and the chapter rail opens the chapter list or seeks directly. When the playback response omits broadcast times, the phone checks YouTube’s watch page in the background. Completed broadcasts switch from relative time to a calendar date after 24 hours and label an end estimated from the archived duration.

- **Phone transcripts:** Open the transcript below Chapters when readable captions are available. Filter cues with the search field or tap a timestamp to seek exactly. Follow playback highlights the next cue 150 ms early. Turn it off in the open menu to freeze the highlight and list. Tapping a cue still selects and seeks to that cue. Rolling automatic captions omit repeated words from earlier snapshots. The transcript language is independent of player subtitles. Back returns to the same place in the description.

- **Watch later on phones:** Dragged rows use a solid background that matches the list in light and dark themes, including while the row settles into place.

- **Phone Browse toolbar:** Switch audio appears first when enabled, followed by Podcast, Cast, Search, Feedback, and Account.

- **Phone Browse:** The pull-to-refresh spinner follows the drag below the visible header and retreats when released early. During a refresh, the current cards stay visible until the new feed is ready to draw.

- **Sleep timer:** Using video or podcast player controls restarts the selected interval, including when resuming from the screen or a headset after the timer pauses playback.

- **Phone comments:** Edit your own comments and replies from their action menu. The editor opens with the original text and keeps your changes available to retry if saving fails. Links and timestamps stay tappable after saving.

- **Channel video search on phones:** Tap the search icon on any channel tab to find videos from that channel, including older uploads. Scroll to load more results and tap a video to play it. Close search to return to the same tab and scroll position.

- **Phone notices:** The background fits the text and action up to 80% of the safe width. Two-line messages balance at word breaks. The podcast activation hint and Watch later notices use the same background as other phone notices. Show action notices 4 dp below the button or above it when space is tight. After a menu closes, use its opener. If the button is no longer visible, show the notice at the bottom. Quick-add to Watch later shows progress immediately, then updates with the result and offers Undo after a successful addition. If you leave the screen during a menu operation or Watch later addition, its result appears on the current screen or as a toast when the app is in the background.

- **Phone podcast mode:** Use the Podcast button in the main Browse toolbar or beside Cast in the phone player controls to play a separate audio stream in the background or with the screen off. Both buttons reflect the same setting. The app remembers the setting and returns to video at the current position when you switch it off. If the video has no supported separate audio stream, the player shows a notice. Scheduled livestreams keep checking for the broadcast to begin. On-demand podcasts using generated DASH can recover from expired audio segment links without reloading playback. The inactive Podcast icon is white in both themes, with a thin dark outline in light theme. Turning it on shows a short hint beside the button. Holding the button no longer repeats its label. The Podcast button follows the same spacing as neighboring browse toolbar actions. Podcast playback keeps the CPU and Wi-Fi available while the screen is off. The phone preserves the active playback service during temporary network interruptions and source changes. Podcast playback honors the selected recovery policy for experimental SABR streams.

- **Switch audio on phones:** After updating, enable Show Switch button in Settings > General to display the Switch audio button on both the Browse and player screens, even if it was visible in an earlier version or preview. Turning the setting off returns audio to the phone.

## 1.19.0 - 2026-11-26

- **Feedback images:** Attach up to three static PNG or JPEG images using Android's file picker. Preview or remove images beneath Description. JPEGs keep their intended orientation. Attachments stay with the session draft and are retried together with the message until the receiver confirms acceptance.

- **Phone notices:** Bottom notices are centered at 80% of the available window width, 12 dp above system navigation or the safe bottom edge, independent of app navigation and the mini-player. Long text wraps while actions remain accessible. Resizing keeps the width and bottom gap without adding artificial safe-area offsets.

- **Feedback form:** Error/Improvement selection switches instantly without animation or background highlight; only the radio indicator changes; Description cursor and multiline text start at the top.

- **Feedback:** Send errors and improvements from a circular speech-bubble toolbar icon. Type uses one radio group, while Screen is an optional dropdown with no automatic selection. All fields have persistent labels and consistent spacing, Description is twice as tall, instructions are shorter, and the Function field is removed. Drafts survive closing the form, backgrounding and failed delivery within the current app session. Ending the app session or successful delivery clears them. Unchanged retries keep their original message and ID. Closing cancels a pending request, and delivery clears the draft only after a matching receipt.

- **Playlists open directly below the player:** Show the loaded playlist directly below the player, with the current video marked. The heading includes its position, playlist size, owner and privacy icon. Removed the collapsed playlist card and unrelated loading placeholders.
- **The current video starts below the playlist heading:** Opening a playlist positions the selected row at the top of the list. Near the end, scrolling stops at the last row without adding empty space.
- **Pull down to reveal video details:** Playlist pages initially show the list. Pulling down past the first row reveals video information, actions and comments. Scrolling up hides that information before moving the list.
- **One-line video titles with an edge fade:** Long titles stay on one line and fade at the edge. A second line shows channel and video details, with a real channel handle when available. Tap more to read the full title, metadata and description.
- **Independent repeat and shuffle controls:** Buttons beside the playlist title control repeat and shuffle for the current session. Repeat the playlist or one video while keeping shuffle independent. Global settings stay unchanged. Next and autoplay follow the source and stop at the end when repeat is off; Play next retains priority and returns to the source afterward.
- **Clearer recommendation settings:** Renamed the recommendation setting and clarified which video sources it affects.

## 1.18.0

- **Salut public release:** player, channel, playlist and interface improvements based on NewTube 1.17.1.
- **Updates from GitHub:** check for releases, download an update and install it with Android confirmation.
- **Playback fixes:** closing system picture-in-picture also closes the underlying mini-player session.
- **Manual YouTube link setup:** a guide for choosing Salut as the handler for YouTube links.
- **Quality selection:** compatible NewTube fixes preserve per-video choices and adaptive defaults.
