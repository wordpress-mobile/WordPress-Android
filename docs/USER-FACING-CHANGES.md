# User-Facing Changes

A rolling log of changes a customer could notice. Newest entries at the top.

What belongs here and how to write an entry: [`USER-FACING-CHANGES-DOCUMENTATION.md`](USER-FACING-CHANGES-DOCUMENTATION.md).

---

<!-- Add new entries directly below this line. -->

- **Replying to a comment no longer affects the comments next to it**
  When you swiped between comments and sent a reply, an unsent reply on the comment before or after it could be cleared, and that comment was approved if it was pending, marked as spam or in the trash. Sending a reply now affects only the comment you replied to.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** My Site → Comments → a comment → swipe to another comment; Notifications → a comment → swipe to another notification
  - **Notes:** Affects only the older comment screen. It opens for self-hosted sites connected without an application password, for WordPress.com sites while the `android_wp_rs_wpcom` flag is off, and from notifications for sites that aren't in the app.

- **Unsent comment replies are deleted when you log out**
  An unsent reply to a comment is kept as a draft, but logging out of WordPress.com didn't delete it, so the next person to log in on the same device could see it in the reply box. Logging out now deletes all unsent replies.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Me → Log out; Reader → a post → Comments; My Site → Comments → a comment; Notifications → a comment
  - **Notes:** This includes unsent replies on self-hosted sites that stay in the app after logging out.

- **New block editor opens when one of its scripts fails to download**
  The new block editor no longer shows "Failed to load editor" when a single plugin or theme script fails to download, such as `stats.wp.com` being blocked by a Private DNS or ad-blocking setting. It opens without that script, and the next time the editor opens it tries to download the script again.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: gutenberg_kit (or experimental_block_editor while gutenberg_kit is off)
  - **Where:** Opening any post or page in the new block editor
  - **Notes:** A block that relies on the missing script may not work until it downloads.

- **No crash when no app can choose files in the new block editor**
  Choosing a file in the new block editor, such as from an Image or File block's Upload button, no longer crashes the app when no app on the device can pick files, for example when the system Files app is disabled. The editor shows "No app is available to choose files." instead.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: gutenberg_kit (or experimental_block_editor while gutenberg_kit is off)
  - **Where:** New block editor → Image, Gallery or File block → Upload

- **Reblog is back in Reader Gallery mode, the native post view and Saved**
  Gallery mode, the native post view and the Saved list had no way to reblog a post, so it took switching to List view or "Show with the web view" to reblog. A gallery tile's menu now offers Reblog alongside Save and Like, the floating action bar on a post opened natively has a Reblog button in place of Share (now in the post's ⋮ menu), and saved posts have Reblog again.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → Gallery mode → a tile's ⋯ button or long press; Reader → open a post → floating action bar; Reader → Saved
  - **Notes:** As in List view, Reblog doesn't show for private posts or when signed out, nor for a page saved by its address. Saved can't tell a post is private until Reblog is tapped, so there it shows "Posts from private sites can't be reblogged" instead.

- **Feedback form's support link opens the new support screen**
  The support link in the app's feedback form sent you to the old Help & Support screen even when
  the new support experience was enabled everywhere else in the app, so the same session could show
  two different support screens. The link now opens whichever support screen the rest of the app is
  using.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** `Flag: new_mobile_support_flow`
  - **Where:** Post editor → ⋮ → Send feedback → the link at the end of the note above the message
    box ("Contact Support screen." on Jetpack, "community forums." on WordPress). The same form,
    with the same link, also appears after switching away from the new Stats screen and after
    turning off the experimental block editor.
  - **Notes:** Users on the new support flow also stop being sent down a Zendesk ticket path that
    the new flow cannot show replies for. With the flag off the link still opens the old Help & Support
    screen; what it does there is unchanged, though the ticket it opens now records that you came
    from the feedback form and which site you had selected. The link on WordPress is labelled
    "community forums." but has never opened the forums directly, only the screen they are listed
    on — and on the new support screen there is no forum entry at all, so for WordPress users on the
    new flow the forums are no longer one tap away.

- **Reader shows posts beside the feed on tablets and wide screens**
  When the app's window is at least 840dp wide (tablets, unfolded foldables, and some phones in landscape), the Reader shows the feed in a column on the left and the selected post on the right, instead of opening each post full screen. Until a post is chosen, the right side says "Select a post to read". Switching to another feed clears it.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → Subscriptions, Discover, tag feeds, lists and Saved
  - **Notes:** Posts opened beside the feed can't be swiped through as they can full screen; tapping another card in the feed opens that post instead. The post has no back arrow there; back closes it (or first leaves a fullscreen video). Narrower windows, and posts opened from elsewhere (notifications, search, a site's or tag's own feed, related posts), open full screen as before. A post stays open when the window narrows and comes back when it widens again.

- **Unsynced drafts open in the editor that matches their content**
  A draft that has never uploaded now opens in the same editor as an uploaded post with the same content. A draft with blocks opens in the new editor, even when "Use block editor" is off; before, it opened in the previous block editor. A draft without blocks, such as a duplicated classic post, opens in the classic editor; before, it opened in the new editor whenever "Use block editor" was on.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: gutenberg_kit
  - **Where:** Posts or Pages → open a draft that hasn't uploaded yet, or … → Duplicate
  - **Notes:** Only applies when "Use the new editor" is on (Site Settings → Editor). Empty drafts still open in the editor "Use block editor" picks.

- **Liking a comment from the notifications list now works on Jetpack sites added over XML-RPC**
  On a Jetpack site that was added to the app with its own site address rather than through WordPress.com, tapping the Like star on a comment notification lit it up but never sent anything, so the star went back to unliked on the next refresh. The like now registers.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Notifications → the Like star on a comment notification
  - **Notes:** Sites added through WordPress.com were never affected. The like had always been sent for a comment on a blog that is not in your own site list, so this only closes the gap for sites you do have.

- **Comment like state and like errors come from the server**
  Opening a comment now reads from WordPress.com whether you have liked it, so a comment you liked or unliked on the web or in another app shows the right state. When liking or unliking fails, the message now comes from the server when it gives one, instead of always reading "An error occurred".
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** `Flag: android_wp_rs_wpcom`
  - **Where:** My Site → Comments → a comment → Like under the comment body; Notifications → a comment notification → the opened comment
  - **Notes:** This is the new comment screen only. A site reached over the WordPress.com REST API also opens it when it was added with an Application Password, with no flag involved. Only sites reached over the WordPress.com REST API show the Like control at all, so self-hosted sites signed in with an application password are unaffected. Liking from the notifications list keeps showing what the app last stored, and a failure there is still silent. Before, the state came from whatever the app had last saved for that comment, so re-opening a comment could show "Like" on one you had already liked; a comment opened for the first time was already correct. If the state can't be fetched, the screen falls back to the state it had saved, then to the notification it was opened from, before showing it as not liked. A like also survives a refresh that begins before it lands: previously, editing a comment moments after liking it could leave the comment showing as not liked while the server had the like.

- **New block editor loads on WordPress.com sites that used to have hosting features**
  On a WordPress.com site that once had hosting features (Atomic) and was later moved back, the new block editor could fail to open with "Failed to load editor — Unknown error with status code: 404". It now loads.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: gutenberg_kit (or experimental_block_editor while gutenberg_kit is off)
  - **Where:** My Site → Create → Blog post (or open any post or page)
  - **Notes:** Only affects sites where the app created an application password while hosting features were on.

- **"Send" no longer breaks across two lines in a support ticket reply**
  In languages whose title is longer than the English one — Spanish, for example, where "Add more info" reads "Añadir más información" — the reply sheet's header squeezed the "Send" action until it wrapped onto two lines. The title now sits on its own line above Cancel and Send, so it has the full width of the sheet: it is no longer cut off — in German it used to lose a word — and both actions stay on one line. A long author name on a ticket message can no longer push that message's timestamp onto a second line either.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: new_mobile_support_flow
  - **Where:** Me → Help & Support → Get help → a ticket → Add more info (or Reply)

- **Reader posts with links in their headings open in the native reader**
  Reader posts whose headings contain links now open in the native post view, with the link tappable. Before, these posts switched to the web view. Headings in the native view also keep their bold and italic formatting, which was dropped before.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → any feed → open a post
  - **Notes:** An image inside a heading, such as a linked site banner, now shows below the heading. Before, it was left out of headings without links.

- **Discover feeds no longer refresh every time a post is closed**
  Going back to a Discover feed (Freshly Pressed, Recommended or Latest) from a post no longer shows the refresh spinner and fetches posts each time. Like other Reader feeds, it checks for new posts on return at most once every 10 minutes. Before, Recommended could also replace its posts and jump back to the top.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → Discover → Freshly Pressed, Recommended, Latest
  - **Notes:** Pull-to-refresh still fetches right away. The 10 minutes start again whenever the app is restarted, the followed tags change, or the app language changes, so the feeds always fetch on the next visit after any of those.

- **Reader posts with Spotify, SoundCloud, social and other embeds open in the native reader**
  Reader posts containing embeds such as Spotify, SoundCloud, Bandcamp, maps, audio files, videos from hosts other than YouTube, Vimeo and VideoPress, or posts from X, Instagram, Bluesky and TikTok now open in the native post view, with the embed shown and playable in place. Before, these posts briefly showed the native view's header and then switched to the web view.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → any feed → open a post
  - **Notes:** An embed stops playing when it's scrolled off-screen or the reader swipes to another post, as native videos already did. A social post shows as a card with its text until the platform has drawn it, and stays a card if it can't be drawn. Posts with audio, video or embedded players served over plain http still open in the web view.

- **The app says when it creates an application password for a site**
  When the app connects to a site by creating an application password for it on its own, My Site now shows a message saying so: "Application password created. Jetpack uses it to connect to <site address>." (or "WordPress" in the WordPress app), with a View button that opens the site's Application Passwords list. From WordPress 7.2 the site emails the user whenever a password is added to their account, and until now nothing in the app explained where that email came from.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Everyone
  - **Where:** My Site, after opening a site the app had to authenticate
  - **Notes:** Only for passwords the app creates by itself. Signing in through the browser, or confirming the "Create" dialog, already tells the user what is happening and shows nothing extra. A password the app creates and immediately revokes, because the site's server strips the Authorization header, shows nothing either — the app never gets to use it. The message waits until My Site is on screen, so it can appear a moment after the site opens, and then stays there until it's swiped away or View is tapped rather than disappearing on its own.

- **Editor settings reordered and follow "Use the new editor"**
  "Use the new editor" now sits right after "Use block editor", above the two settings it controls. When it's off, "Use theme styles" and "Use third-party blocks (beta)" stay visible but greyed out, with a note to turn on the new editor, instead of disappearing. Turning it on or off updates them straight away, where before they only changed after leaving and reopening Site Settings. "Use the new editor" also stays available when "Use block editor" is off, with a note that it then only applies to posts and pages that already contain blocks; before, it was greyed out even though those posts still opened in it. The four settings are now in sentence case.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: gutenberg_kit
  - **Where:** My Site → More → Site Settings → Editor
  - **Notes:** The sentence-case "Use block editor" is the only part everyone sees. "Use the new editor" and the greyed-out state need the `gutenberg_kit` remote flag, and "Use third-party blocks (beta)" also needs `gutenberg_kit_plugins`. Simple WordPress.com sites don't show "Use block editor".

- **Reader no longer shows "Load more posts"**
  When a Reader feed refreshes with more new posts than it fetches at once, it no longer shows a "Load more posts" divider between the new posts and the ones seen before. The feed shows the newest posts from the top, and scrolling down loads older posts without a break. While the feed is scrolled down or one of its posts is open, those new posts wait until it's back at the top, so it never jumps away from where the user was. A refresh now fetches 20 posts instead of 7 (Discover's Recommended feed, whose server sets the size, still gets 7), so this happens less often.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → Subscriptions, Discover and tag feeds
  - **Notes:** When this happens, the older posts the feed had already loaded are dropped and fetched again on scrolling, so they're no longer readable offline until then. Discover's Recommended feed gets a different set of posts on almost every refresh, so it usually starts over from the top when it refreshes. Saved posts (Reader → Saved) are not affected.

- **Reader's Saved list gets the same post actions as the other feeds**
  Posts in the Reader's Saved list can now be liked, and they have the same ⋯ menu as the other feeds (Visit site, Share, Follow, Block or report). In the gallery layout, a saved post's menu shows Saved, Like with its count, and Share, as in the other feeds, instead of only Saved.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone whose saved posts sync with their WordPress.com account
  - **Where:** Reader → Saved → a post's ⋯ menu, or a long press on a gallery tile
  - **Notes:** Reblog stays off in the Saved list. A page saved by its address still only offers removing it. The first action on a post saved on another device loads the post first, so it needs a connection.

- **Subscribing to a blog in the Reader confirms it**
  Subscribing to or unsubscribing from a blog on a post card, in a post's menu, on a post's detail or on a blog's preview now shows a message saying so, naming the blog: "Subscribed to <blog>" or "Unsubscribed from <blog>". Unsubscribing, and subscribing to a feed, previously showed nothing at all. The offer to turn on the blog's post notifications, which used to be the only message shown and only when subscribing to a WordPress.com blog, is now the Enable notifications button on the "Subscribed to <blog>" message.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → a post's blog → Subscribe / Subscribed, the Subscribe action in a post's menu, and a post's detail header
  - **Notes:** The message now appears once the change has gone through rather than as soon as the button is tapped, so a subscription that fails no longer offers notifications for a blog you aren't subscribed to. Feeds still can't have post notifications, so their message has no button. The Subscribe buttons on a liker's profile, under Reader → Subscriptions and on the suggested-blog cards are unchanged and still give no confirmation.

- **Reader's block and report actions moved to a "Block or report" submenu**
  A Reader post's more menu no longer lists Block this site, Block user, Report this post and Report this user at the bottom. They're now under a single "Block or report" item, which opens them in place of the menu's other items, with a back row to return to the menu.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → a post's ⋮ menu, in the feeds and on the post detail
  - **Notes:** Block user and Report this user still only appear for WordPress.com authors. The order inside the submenu is the blocks, then the reports.

- **Reader's "Mark as seen" and "Mark as unseen" removed**
  The Reader's more menu no longer offers "Mark as seen" or "Mark as unseen", on post cards or in post detail. Opening a post still marks it as seen, as on iOS and the web, and a seen post's title shows dimmed in the post list.
  - **Apps:** Both
  - **Type:** Moved
  - **Availability:** Everyone
  - **Where:** Reader → any post's ⋯ menu
  - **Notes:** There's no way to mark a post as unseen in the app any more. Seen state syncs with WordPress.com, so a post opened on another device or the web also shows as seen. The unread counts in the Subscriptions filter no longer depend on a remote flag.

- **Reader's Tags feed is one stream with tag chips**
  The Reader's Tags feed no longer shows a row of posts for each followed tag. It's now one feed, in the gallery or list layout chosen for the other feeds, with a row of chips at the top: All, then each followed tag, then + to manage the followed tags. All shows the newest posts from every followed tag, the same stream as Discover's Latest, and a tag's chip shows only that tag's posts. Swiping sideways moves between the chips.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → Tags
  - **Notes:** The filter button in the Reader's top bar is gone for Tags, since the chips replace it. The list/gallery layout switch now shows on Tags too. Since All shares Discover's Latest stream, following or unfollowing a tag now refreshes Discover → Latest as well, replacing its posts with the newest for the new set of tags.

- **Feedback prompt when turning off the new editor in Site Settings**
  Turning off "Use the new editor" in Site Settings now asks whether you'd like to share feedback on the new editor, like the prompt shown when turning the experimental editor off in Experimental Features. Send feedback opens the feedback form; Not now closes the prompt.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Flag: gutenberg_kit
  - **Where:** My Site → Site Settings → Editor → Use the new editor (switch off)
  - **Notes:** The editor switch is saved whichever button is chosen. Choosing "Switch back" on the new-editor notice does not show this prompt.

- **Plugin detail redesigned**
  A plugin's detail screen now looks like Reader's post detail: the plugin's banner runs edge to edge under translucent back and remove buttons, and the details sit on a rounded sheet over it. Install and Update are filled buttons.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** My Site → Plugins → any plugin
  - **Notes:** The status bar is hidden on this screen. A plugin without a banner gets a short coloured header instead, in a colour that stays the same for that plugin.

- **Post stats show the post's newsletter numbers**
  A post's stats screen in the redesigned Stats now has an Emails card with Emails Sent, Open Rate, Unique Opens and Total Opens for the newsletter email that went out with that post, which the iOS app already showed and Android did not. A post that was never emailed gets the card too, explaining that it hasn't been sent as a newsletter with a Learn more button that opens what one is, the way the web does.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → a post (from Posts & Pages, for example) → Emails card, under the views chart
  - **Notes:** Only posts get the card: pages and attachments, which share the same screen, do not. The figures come from a second request made once the views have loaded, so the card holds its place and shimmers for a moment before they land, and is left out altogether when that request fails rather than failing the screen. Whether an email went out is read from the send count, since nothing in the response says so outright. A post that went out but was never opened shows its sends with zeroes beside them, and Open Rate is shown as a dash when there is no rate to report. Unique Opens counts each recipient once, except on a post published on or before 16 August 2023, where WordPress.com has no per-subscriber data and repeats Total Opens there — so on an old post the two can agree, and Open Rate, which is worked out from Unique Opens, can read above 100%. The site-level Emails card under Subscribers, which lists opens and clicks per post, is unchanged.

- **Sharing a link with a `$` into the app no longer crashes**
  Sharing text into the app to start a new post no longer crashes the editor when a link in the text contains `$` or `\`. The link appears in the post as it does for any other shared link.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Another app's share sheet → WordPress or Jetpack → new post
  - **Notes:** Before, the editor crashed while opening, the shared text was lost, and sharing the same text again crashed again. Both the new block editor and the previous editor were affected.

- **Wide and full width alignments for top-level blocks in the new block editor**
  On sites whose theme sets content and wide widths, such as most block themes, the Align menu of a top-level block like an Image now offers Wide width and Full width, showing the theme's sizes. Before, both were listed as "Not available". Content and wide blocks are also sized to the theme's widths.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: gutenberg_kit (or experimental_block_editor while gutenberg_kit is off)
  - **Where:** New block editor → select an Image or other block → Align in the block toolbar
  - **Notes:** Sites using a classic theme, which sets no widths, are unchanged.

- **Playlist block opens the media library in the new block editor**
  Tapping Media Library in a Playlist block, or Add track on an existing playlist, now opens the media library and adds the chosen file as a track. Before, nothing happened.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: gutenberg_kit (or experimental_block_editor while gutenberg_kit is off)
  - **Where:** New block editor → Playlist block → Media Library or Add track
  - **Notes:** The picker adds one audio file at a time.

- **More of the new block editor is translated**
  The message shown when the editor crashes now reads "The editor has encountered an unexpected error. Please reload." and is translated, as is the screen reader label of the button below the content, now "Add default block" instead of "Add paragraph block". The editor's own messages, such as the Working Offline badge, the load error screen, the plugin loading failure notice and the VideoPress settings notice, can now be translated by the app.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: gutenberg_kit (or experimental_block_editor while gutenberg_kit is off)
  - **Where:** New block editor in a language other than English
  - **Notes:** The editor's own messages stay in English until their translations ship with the app, which follows the usual translation cycle after these strings are merged into the app's strings at code freeze.

- **Interrupted media library uploads resume on their own**
  Media added to the media library that failed because the connection dropped or timed out, or that was stopped because the app was closed or the system ended the upload, now starts uploading again by itself the next time the app comes to the foreground or the connection returns. Each item is resumed at most three times in a row; after that it stays failed until the user taps Retry, which starts the count again.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** My Site → Media (uploads added from the media library, not from inside a post)
  - **Notes:** Uploads cancelled by the user are never resumed. Uploads that had already failed or got stuck before updating to this version aren't resumed either. Uploads left behind when the app was closed are picked up for every site, not just the selected one. Media inside a post still resumes with the post, as before.

- **Delete and preview posts that haven't been uploaded**
  Each post in the "Not uploaded" sheet now shows up to two lines of its text under the title, or "No content" when it has no title, content, excerpt or featured image. Each post's menu also has Delete, which removes it from the device after a confirmation that names the post.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Sites added with an Application Password; WordPress.com sites behind `Flag: android_wp_rs_wpcom`
  - **Where:** My Site → Posts → banner above the tabs → a post's ⋮ menu → Delete
  - **Notes:** Before, every untitled post read "(Untitled)", so telling them apart meant opening each one, and the only way to get rid of one, such as an empty post left behind when the app was closed while the editor was open, was to add content, upload it and then trash it. The preview comes from the post's excerpt or, without one, its content. These posts were never on the site, so a deleted one has no copy in the trash to restore. A post that is uploading can't be deleted: the sheet closes and says it's uploading. A post that finishes uploading while the confirmation is open isn't deleted, and a message says it was uploaded to the site. A post whose content is only media, such as a single image, shows no preview line and isn't marked "No content". This replaces the earlier note that these posts couldn't be deleted from the list.

- **Media type filters stay in sync with the site**
  Refreshing Documents now picks up .txt files uploaded elsewhere and removes ones deleted on the site, without loading All first. On self-hosted sites signed in with an application password, the Images, Videos, Audio and Documents filters now load only that type, and loading more no longer repeats or skips items.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** My Site → Media → Documents (and the other type filters); the File block's media library picker
  - **Notes:** On self-hosted sites the app reaches through the REST API, .txt files are only fetched with Documents on WordPress 6.9 or later, and only once the app has read the site's version (it reads it over XML-RPC, so a host that blocks XML-RPC keeps the old behaviour). Elsewhere they still appear only after All has loaded them.

- **QuickPress shortcuts open the current editor**
  A QuickPress home screen shortcut now opens the same editor as creating a post from inside the app. Before, it kept the editor chosen when the shortcut was pinned: a shortcut made while the new block editor was on kept opening it after the user switched back, turned off Use the new editor or Use Block Editor, and a shortcut made before the new editor was on never opened it.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: gutenberg_kit
  - **Where:** Home screen → add a widget or shortcut → the app's QuickPress shortcut
  - **Notes:** Fixes shortcuts that are already pinned; deleting and recreating the shortcut is no longer needed. The app's built-in "New post" launcher shortcut was not affected. The experimental block editor setting caused the same problem without the flag. With the flag on, a shortcut for a site the app has no application password for opens the previous editor instead of the Application Password Required screen, as creating a post in the app does.

- **Media uploads retry on their own after a dropped connection**
  When a media upload fails because the connection dropped or timed out, the app now tries it again automatically, up to twice more, after 5 and then 20 seconds. While it waits the item keeps showing as uploading, and an error is shown only if every attempt fails.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Media library uploads; images and videos added in the block editor (except the new GutenbergKit editor) and the classic editor; media attached to a post being published
  - **Notes:** Errors that won't go away on their own, such as a file that's too large, a full site or a permissions problem, still fail straight away, as do errors the site itself returns and failures after the whole file was sent, because the site may already have saved it and a retry could create a duplicate. Uploads in the GutenbergKit editor are handled by the editor itself and don't retry. Also, when Android stops a long-running upload because of its background time limit, media uploaded straight to the library now shows the failed-upload notification with a Retry button; previously it failed with no notification.

- **Media uploads leave out where a photo was taken**
  "Remove location from media" is now on by default, so photos uploaded from the app no longer publish the GPS coordinates where they were taken. It was off by default, and anyone who downloaded the original file from the site could read the location, often the user's home. The setting also now works when "Optimize images" is off: it used to silently leave the location in the uploaded photo on Android 10 and later, and on Android 9 and earlier it removed the location from the user's own copy of the photo in their gallery, which it no longer touches. Anyone who had already turned the setting off keeps it off across an app upgrade, though signing out of WordPress.com resets it along with the other app settings.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Me → App Settings → Media → Remove location from media
  - **Notes:** HEIC/HEIF photos and videos can still carry their location when "Optimize images" is off, since the app can't rewrite those formats yet. A photo whose location can't be removed is no longer uploaded: it fails with an error rather than publishing the location. Picking it as a featured image or uploading it to the media library says "Couldn't remove the location from this media, so it was not uploaded"; inserting it in a post shows the editor's generic media error instead. Matches the iOS app, which has always removed location by default.

- **Links to a specific comment open that comment**
  Opening a WordPress.com post link that ends in `#comment-123` now jumps to and highlights that comment. Before, the app opened the post's comments without going to the linked comment.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Opening a WordPress.com post link in the app → Comments
  - **Notes:** Only links with a `#comment-` fragment are affected. `#comments` and `#respond` links already worked.

- **Notice on My Site when a server blocks application passwords**
  When a site's server strips the Authorization header, so no application password can work, My Site shows "Your server is blocking sign-in with application passwords. Contact your hosting provider for help." The notice has no button. The app no longer leaves a new, unusable application password in the user's profile on the site each time it tries to set one up in the background.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Everyone
  - **Where:** My Site
  - **Notes:** Mostly affects Jetpack-connected sites, whose application passwords the app creates without asking. After the host is fixed, the notice goes away after a pull-to-refresh on My Site or an app restart.

- **Smooth slow scrolling in Reader posts**
  Scrolling a Reader post slowly no longer makes the post jitter up and down while the top bar slides away or back.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → any post
  - **Notes:** The jitter started in 28.0 and only happened while the top bar was partly hidden, so a quick swipe that hid the bar fully scrolled smoothly.

- **Stats hourly times follow your device's 12- or 24-hour setting**
  Hours in the redesigned Stats Traffic chart are now written on the clock the device is set to. The Views chart's hourly axis showed 24-hour times such as "14:00" whatever the device was set to; it now reads "2 PM" for anyone on a 12-hour clock, and selecting an hourly bar names it "Nov 9, 2:00 PM" rather than "Nov 9, 14:00". A 12-hour hour is written the way the language writes it, so it is "2 pm" in British English, "午後2時" in Japanese and "du. 2" in Hungarian, not an English "2pm" everywhere. Readers on a 24-hour clock keep 24-hour times, now also written the way their language writes them: most languages are unchanged at "14:00", while some drop the leading zero on single-digit hours ("9:00" rather than "09:00" in Japanese, Spanish, Hebrew, Czech, Hungarian, Slovak and Vietnamese), use their own separator ("09.00" in Danish and Indonesian) or add their own hour marker ("09:00 ч." in Bulgarian, "09 h 00" in Canadian French). Separately, when the chart is set to Hours over a window longer than a day, its axis now labels one tick per day with that day's date ("Nov 9", "Nov 10") instead of labelling hours; the hour is still shown when a bar is touched or selected.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic → Views card (chart axis, and the label above the chart when a bar is selected)
  - **Notes:** The clock comes from the device's "Use 24-hour format" setting, and from the language's own habit when that setting has never been touched — the same source the Stats "Most popular time" card already used, so the two now agree. The old (non-redesigned) Stats screen is unchanged and still prints "2pm" for everyone, including readers on a 24-hour clock, so for as long as both screens exist they can disagree about the same hour; it was left alone because it is being replaced. The day labels on an hourly multi-day axis replaced hour labels that counted *down* left to right ("00:00 23:00 22:00 21:00"), because the spacing between labels was not a whole number of days and no day was named anywhere. Which hours are available to chart is unchanged.

- **Post's Subscribe button keeps up with a subscription made from a liker profile**
  Subscribing to a blog from a liker's profile card now leaves the post you came from showing "Subscribed", so the post's own Subscribe button no longer silently unsubscribes you the next time you tap it.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → a post → its likes → a person whose blog is the post's blog → Subscribe, then back to the post
  - **Notes:** It only looked wrong when the liker's blog was the same blog as the post's, which is the usual case for an author who liked their own post. Whenever the post comes back on screen the button now reads the same list of subscriptions its own tap reads, so the two can no longer disagree, and a subscription changed anywhere else -- on the web, say, once the Reader has synced it -- is picked up too.

- **My Site no longer crashes when the app is restored on Android 13**
  The app no longer crashes when Android 13 restores the My Site screen, for example when returning to the app after the system closed it in the background.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** My Site
  - **Notes:** Only Android 13 devices were affected, starting with version 28.0.

- **New block editor becomes the default for sites in the rollout**
  When the rollout reaches a user, sites that use the block editor open posts and pages in the new block editor (GutenbergKit) instead of the previous one. The first time this happens for a site, My Site shows a sheet titled "You're on the new editor", with "Got it" and "Switch back". Site Settings has a "Use the new editor" switch to change it per site. The earlier "A better block editor is coming" sheet with "Activate" and "Maybe later" is gone, and the Site Settings switch, previously "Try the new editor", is renamed.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: gutenberg_kit
  - **Where:** My Site (one-time sheet); My Site → Site Settings → Editor → Use the new editor; Me → App Settings → Experimental features
  - **Notes:** Choices made with the old "Try the new editor" switch or the old sheet are not kept: a site someone opted out of before moves to the new editor once the flag reaches them, and the new sheet appears even if they saw the old one. Sites that use the classic editor keep it for new posts and get no sheet, but their existing posts that contain blocks now open in the new block editor instead of the previous one, and the Site Settings switch is greyed out for them. While the flag is on, the "Experimental block editor" toggle in Experimental features is hidden, because the flag decides the editor. When the flag is off, the toggle is back, every site uses the previous block editor whatever was chosen unless that toggle is on, and neither the sheet nor the switch appears; turning the flag back on restores each site's latest choice. The sheet shows once per site, and dismissing it any way, including swiping it away, counts. Users who can't open Site Settings for a site, such as authors and editors on WordPress.com sites, can only switch back from the sheet, so its text tells them to tap "Switch back" now instead of pointing to Site Settings. Sites other than Simple WordPress.com sites (self-hosted, Jetpack-connected and Atomic) need an application password for the new editor, which the app normally creates without asking. While the app has none for a site, usually because the site blocks creating one, that site stays on the previous editor and gets no sheet; it moves to the new editor once the app has a password for it.

- **VideoPress blocks kept intact in the experimental block editor**
  Opening a post with a VideoPress video in the experimental block editor no longer converts the video to a plain Video block. The block shows the video with a notice that its settings can be edited on the web; the first tap selects it and the next plays it. If the preview can't load, it shows "Sorry, this content could not be embedded." with a Try again button.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: experimental_block_editor, gutenberg_kit_plugins
  - **Where:** Experimental block editor → a post containing a VideoPress video
  - **Notes:** Applies only when the site's plugin blocks load (My Site → Site Settings → Editor → Use Third-Party Blocks (Beta)). Previously the conversion dropped the video's VideoPress settings and saved the post on close even when nothing was edited. A private video's preview shows "This video is private". Also applies on sites opted in to the new editor from the announcement sheet or Site Settings → Editor → Try the new editor, which appear only when the remote `gutenberg_kit` flag is on; that flag is currently off for everyone.

- **Unedited posts stay unchanged in the experimental block editor**
  Closing a post in the experimental block editor without editing it no longer saves a changed copy when the post has blocks the editor updates on open, such as headings or paragraphs aligned with an older format.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: experimental_block_editor
  - **Where:** Experimental block editor → open an existing post, then close it without editing
  - **Notes:** Also applies on sites opted in to the new editor from the announcement sheet or Site Settings → Editor → Try the new editor, which appear only when the remote `gutenberg_kit` flag is on; that flag is currently off for everyone.

- **Subscribe to someone from their liker profile**
  The profile card you get by tapping a person in a post's Likes list now has a Subscribe button next to their site, so you can subscribe to their blog without leaving the list and finding them in the Reader. The button reads "Subscribe" or "Subscribed" depending on whether you already follow that blog, and tapping it toggles the subscription.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Everyone
  - **Where:** Reader → a post → its likes → a person in the list (both apps); Notifications → a "likes" notification → a person in the list (Jetpack only); Stats → a post → the likes row → a person in the list (Jetpack only, and only where the new Stats screens are enabled)
  - **Notes:** The same profile card is reached from the Reader, Notifications and Stats, so the button appears wherever that card does — but the three routes are not equally available. Notifications and Stats are Jetpack-only, the Stats route additionally needs the new Stats screens turned on, and in the WordPress app the Reader route depends on the Reader being enabled there. It subscribes to the blog the person's WordPress.com account points at, not to the person, which is why it sits in the card's "Site" section. A liker with no blog has nothing to subscribe to and gets no button; so does one whose blog has no WordPress.com account behind it, in which case the "Site" section is still shown for them. Your own profile, which the list shows like anyone else's once you have liked the post yourself, gets no button either, since WordPress.com does not let you subscribe to a blog of your own. Whether you already follow the blog is read from the subscriptions the app has synced for the Reader, the same source the Reader's own Subscribe buttons use. A subscribe that fails shows an error inside the card and the button goes back to its previous state. The button stays disabled until the subscription has been recorded locally, which is briefly longer than the request itself.

- **Self-hosted sites with an application password refresh over the REST API**
  When the app refreshes a self-hosted site it holds an application password for — on launch, when you switch to the site, when you save a site setting, and when the media library reloads — it now asks the site's REST API instead of XML-RPC. The site's timezone also comes from the REST API now, which reports a named zone such as "Europe/Madrid" rather than a fixed offset, so Stats day boundaries follow daylight saving.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** My Site, for any self-hosted site the app holds an application password for — whether it was signed in to with one through Login → Enter your existing site address, or signed in to with a username and password and given one later
  - **Notes:** Nothing moves in the UI, and no site needs to be signed in to again. Two site details have no REST equivalent, because WordPress publishes neither over its REST API, and both are read over XML-RPC instead. The WordPress version is read at most once per app session, and only while the recorded one is older than 5.9 — the newest version anything in the app asks for — so it stays accurate for the things it gates: **My Site → Plugins** (WordPress 5.5 or later) and the editor's theme support. A site whose server blocks XML-RPC has no recorded version and won't show the Plugins menu, which was already the case before this change. Whether the site is private is recorded when the site is added and is no longer refreshed after that, so a site made private later keeps offering **Save** and **Share** on its media until it is signed in to again. Reading the site's default comment status needs an administrator application password; for a non-administrator the app keeps the value it last recorded, so a later change to that setting won't be picked up.

- **Drafts and Scheduled shortcuts open the new Posts and Pages screens**
  On sites that already get the new Posts and Pages screens, the My Site "Drafts" and "Scheduled" shortcuts now open those screens on the matching tab instead of the older ones. This applies to the shortcuts for both posts and pages. Previously only the main Posts and Pages entries opened the new screens, so the shortcuts landed on a different-looking list for the same site.
  - **Apps:** Jetpack
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** My Site → "Work on a draft post" card; My Site → "Upcoming scheduled posts" card; My Site → Pages card → a draft or scheduled page
  - **Notes:** These shortcuts are My Site dashboard cards, which only the Jetpack app shows, and only for sites it reaches over the WordPress.com REST API — so the sites that can see this change are WordPress.com, Jetpack-connected and Atomic ones, not sites added through the self-hosted login. Which sites get the new screens is unchanged by this: a site with an application password always does, and the rest do only when the android_wp_rs_wpcom flag is on. The app provisions an application password for every site except simple WordPress.com ones, so in practice the sites that see this change today are Jetpack-connected and Atomic ones; simple WordPress.com sites keep the old screens until that flag is on. Upload notifications, blogging reminders, the Stats "schedule a post" prompt and pages deep links that name a site you have added still open the old screens for every site.

- **Reader feeds as a gallery**
  Reader feeds show posts as a staggered image grid by default: the newest post with an image as a large tile, the rest as tiles at their images' own shapes, and posts without an image as colored quote cards. Each tile's ⋯ button (or a long press) offers Save, Like and Share. A toggle in the Reader's top bar switches between the gallery and the list, and a one-time tip points it out. Tag previews use the gallery too, and site previews get a full-width cover of the site's latest images under the status bar. List cards also show featured images at their own shape on an accent color.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → Subscriptions, Discover, Saved or Liked → grid/list toggle in the top bar; Reader → a site or tag preview
  - **Notes:** The layout choice applies to every feed and is remembered. P2s, Automattic and lists stay as lists. In the WordPress app this applies only where the Reader is available (flag `wordpress_android_reader`).

- **Reader posts drawn natively**
  Posts open in a new reading view: the featured image at the top under a rounded sheet, the site and byline with read time, a large title, the body in the app's reading fonts, galleries as grids, tables and code that scroll sideways, footnotes in a sheet, videos that play on tap, a reading progress bar and a pill of save, like, comments and share that hides while scrolling. Posts with content it can't show yet (audio, social and other embeds, links in headings, merged table cells) open in the previous web view instead.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → any post; ⋮ → Show with the web view switches back, and ⋮ → Show natively switches forward
  - **Notes:** Switching renderers applies only while that post is open; it opens natively again next time. Excerpt-only posts show their excerpt. Private Atomic posts wait for the site's access cookie, as the web view did. "Share quote" in the web view's text selection menu shares the selection with the post's link.

- **Reader comments in a sheet**
  A post's comments open in a tall bottom sheet over the post, with a new look: smaller avatars, a one-line name and time, Reply as a text link and likes as a small heart. Dragging the sheet down, tapping above it or pressing back closes it; back from a single comment returns to the list first.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → a post → Comments
  - **Notes:** Replying still opens the reply sheet, with mentions and drafts.

- **Suggested sites and following by URL in the Reader**
  Sites WordPress.com recommends show as a row of cards with a Subscribe button in the empty Subscriptions feed, at the end of every post and in a site preview right after subscribing to it, as well as in Manage subscriptions. Searching the Reader for a site or feed address (with or without https://) shows that site or RSS/Atom feed at the top of the Sites results, where it can be followed.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Everyone
  - **Where:** Reader → Subscriptions (empty); Reader → a post → end of the post; Reader → a site preview → Subscribe; Reader → Search → Sites
  - **Notes:** Suggestions need a WordPress.com account. Only a query with a scheme or "www." switches search to the Sites tab on its own; a bare domain such as example.com adds its row to the Sites tab without switching.

- **Manage subscriptions: sites sorted by latest post**
  In Manage subscriptions, sites are listed by their most recent post on the device, then by name, below the suggested sites.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → Manage subscriptions → Sites

- **Smaller Reader changes**
  On tablets, Reader feeds, posts, comments, search and Manage subscriptions keep a readable width instead of stretching. Posts already seen in Subscriptions show dimmed titles. The end of a post has a Next card that pages to the following post.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader feeds; Reader → a post → end of the post
  - **Notes:** The Next card doesn't show on the last post or for posts opened on their own, such as from a notification.

- **Replying from a comment notification no longer needs XML-RPC**
  Replying to a comment from a push notification now uses the same REST API as the comment screens. On a self-hosted site added with an application password, Reply previously went over XML-RPC, so it failed on a site with XML-RPC disabled while the in-app comment screens worked.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Comment push notification → Reply button
  - **Notes:** Applies to any site the app holds an application password for. Besides self-hosted sites signed in with one, that includes Jetpack-connected and WordPress.com Atomic sites, whose application passwords are minted automatically — their Reply also moves to the new REST path, though it was already REST via a different client, so no behaviour change is expected there. WordPress.com Simple sites are unaffected unless `android_wp_rs_wpcom` is on. The notification's Like button still goes through the old path; liking is a WordPress.com-only endpoint, so it was never XML-RPC. Approve is not covered: that button is not currently offered on comment notifications.

- **Third-party blocks on by default in the experimental block editor**
  The experimental block editor now loads blocks from the site's plugins (e.g., VideoPress, Jetpack blocks) by default. Sites that had the setting off, including any that turned it off by hand, are switched on once on upgrade.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: gutenberg_kit_plugins
  - **Where:** My Site → Site Settings → Editor → Use Third-Party Blocks (Beta)
  - **Notes:** Only applies to sites that support loading editor assets; elsewhere the toggle stays disabled. Users can still turn it off per site.

- **Filtering Reader Subscriptions to a site shows its posts again**
  Picking a WordPress.com or Jetpack site in the Subscriptions filter shows that site's posts again, instead of "This blog is empty".
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → Subscriptions → Blogs filter → a followed site
  - **Notes:** Introduced in 28.0. Feeds followed by URL were not affected.

- **Experimental block editor loading and error screens stay readable after switching dark mode**
  Switching between light and dark mode while the experimental block editor is open no longer leaves its loading or error screen unreadable. Those screens now use the new mode's colors, including their background. The rest of the editor screen keeps the mode it opened in until the editor is reopened.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: experimental_block_editor
  - **Where:** Experimental block editor → the loading screen shown while the editor starts, and the "The editor stopped working" screen with Reload Editor
  - **Notes:** Customers turn the flag on in Me → App Settings → Experimental Features → Experimental block editor. After a switch, these screens appear in the new mode under a toolbar still in the old one. The toolbar, status bar and Post settings pages not following a mid-session switch is existing behavior. Opening the editor in either mode was never affected.

- **Reader in the WordPress app**
  People signed in to WordPress.com see a bottom navigation bar with My Site, Reader, Notifications and Me tabs, and can use the Reader as they would in Jetpack. The Notifications tab doesn't show notifications; it says they're in the Jetpack app and has a button that opens Jetpack, or its Play Store page if it isn't installed. The posts list also gains the "Read" action that opens a post in the Reader.
  - **Apps:** WordPress
  - **Type:** New
  - **Availability:** Flag: wordpress_android_reader
  - **Where:** Bottom navigation → Reader; Bottom navigation → Notifications; Posts → ⋮ → Read
  - **Notes:** Users signed in only to self-hosted sites see no change: there's no bottom navigation bar, Me stays as a row on My Site, and Reader links still offer the Jetpack app. With the bar showing, the My Site "Me" row goes away because Me is a tab. The flag value is applied at app launch, or when the user signs in to WordPress.com, so a change takes effect on the next launch. Push notifications are still Jetpack-only.

- **Swipe between items in media details**
  The details screen for an item in the media library now swipes left and right to the neighbouring items, in the order the library shows them. Edits to the title, caption, description or alt text are saved as soon as you tap Save in the field's editor. Swiping in the full-screen preview still moves the details screen to the same item.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Everyone
  - **Where:** My Site → Media → tap an item
  - **Notes:** Items still uploading are skipped. Image settings opened from the post editor show a single image, as before. A thumbnail that fails to load now shows an error on the page instead of closing the screen.

- **Self-hosted sign-in explains when the server blocks application passwords**
  When a self-hosted site's server does not pass the Authorization header to WordPress, signing in with an application password now stops with a dialog that says "Your server is blocking sign-in with application passwords. Contact your hosting provider for help." Nothing is saved for the site. Before, the sign-in seemed to finish, but features that use the site's REST API failed and the app kept asking the user to authorize the app again.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Login → Enter your existing site address → authorize the app in the browser; also the dialogs that ask a signed-in self-hosted site to create an application password
  - **Notes:** The app checks the new password with one request before saving it. The dialog appears only when WordPress answers that request as if no credentials were sent and the request went to the same address the site returned with the password. The fix is on the host's side: the site's Site Health screen reports the problem as "The authorization header is missing".

- **The Web Address in Account Settings can be cleared**
  Deleting your Web Address and tapping OK now removes it from your profile. Before, the OK button was disabled whenever the field was empty, so an address could be changed but never removed.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Me → Account Settings → Web Address
  - **Notes:** A field containing only spaces still counts as invalid and keeps OK disabled.

- **Tapping a Reader comment opens it**
  Tapping a comment below a Reader post opens the post's comments scrolled to that comment. Tapping a comment in the comments list opens it on its own, with the comment it replies to and its direct replies.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Everyone
  - **Where:** Reader → a post → the comments under the post; Reader → a post → Comments → tap a comment
  - **Notes:** Before, tapping a comment did nothing. In the single-comment view, tapping the "In reply to" line or a reply opens that comment, and Back steps out one comment at a time, then returns to the list at the same place. Reply, like, share and moderation work as in the list, and the reply bar at the bottom replies to the open comment. Pull to refresh only works in the list. The list stops indenting replies after two levels, so on deep threads the "In reply to" line is the only way to see which comment a reply answers. Moderating the open comment closes it, and Undo brings it back in the list without reopening it.

- **Stats chart bars can be grouped by hour, day, week, month or year**
  The redesigned Stats Traffic chart has a new Interval option in the Views card's menu. It picks how wide each bar is — Hours, Days, Weeks, Months or Years — instead of leaving it to the period, so Last 12 months can be charted week by week and Last 3 years month by month. The row that opens the sub-menu names the width the bars are currently at, and the sub-menu's checkmark sits on that same width, so a period nobody has changed the interval on shows the width it picked for itself. Only the widths that give the chosen period a sensible number of bars are offered — the option is hidden entirely when that leaves only one, as on Today — and the choice is remembered per site.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic → Views card → ⋮ menu → Interval
  - **Notes:** Picking the width the chart is already at does nothing, and in particular does not pin it: a period whose interval has never been changed goes on choosing its own width as you move between periods. The interval only changes how the period is sliced into bars — the period itself, the totals' comparison window, and every card below the chart stay where they were. A leading or trailing bar can therefore be partial: Last 7 days charted by Weeks draws two part-weeks, not two whole ones, and tapping such a bar drills into the part that is inside the period. A first bar is only compared against the previous period's when both periods cut it the same way: Last 12 months by Weeks begins on a Monday this year but mid-week a year ago, so the comparison drops its part-week rather than drawing it under a whole one. Where the two part-bars cover different numbers of days, or only the period on screen has one at all, that bar is drawn with no comparison rather than against a mismatched slice of one. Either way the bars after it still line up with the right ones, and the first bar isn't reported as an enormous rise against a single day. Selecting a bar names it in full above the chart: a weekly bar shows the week it covers ("Nov 9 - 15") rather than its first day, and an hourly bar shows its date alongside the time, since Hours can now span more than one day. The interval is kept when the new period can still draw it, and otherwise that period goes back to choosing its own width, so paging back and forth keeps a chosen interval but switching from Last 3 years to Last 7 days clears it. With Views, Likes, Comments or Posts selected the total above the chart does not change with the interval; with **Visitors** it does, because a visitor seen on two days counts once in a weekly bar and twice in two daily bars — this matches the iOS app and the web version. Choosing Hours while a metric other than Views is selected shows "Hourly data not available" with a "Show views" button, since the hourly data only carries views.

- **Redesigned media details screen**
  The media details screen now uses the iOS app's layout below the photo: every field is a one-line row (label on the left, value on the right) in white cards on a gray page. The photo still fills the top of the screen. Title, Caption, Description and Alt text are no longer text boxes: tapping one opens a sheet with a single text field and Cancel and Save buttons. Tapping the URL copies it, replacing the Copy button. The green full-screen button is replaced by a smaller button in the photo's corner, and tapping the photo still opens it full screen. Trash (and Remove image when opened from the editor) moved to the toolbar's overflow menu.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** My Site → Media → tap an item; image settings opened from the post editor
  - **Notes:** Edits still save when you leave the screen. Tapping Save in the sheet only updates the field, and Cancel, Back or swiping the sheet down discards the edit. Section headings ("File Details", "Customize") are gone, "Image Dimensions" and "Video Dimensions" are now "Dimensions", and "Upload Date" is now "Uploaded".

- **Reader saved posts sync with your WordPress.com account**
  Posts saved in the Reader are saved to the WordPress.com account instead of only on the device, so they appear on the web and in the iOS app, and saves made there appear here. Posts already saved on the device are added to the account the first time the app opens after updating. Saved posts show as the same cards as the Reader's other post lists, with only the save and comment buttons; tap the filled save icon to remove a post. Saving and unsaving work offline: the change shows straight away and reaches the account once the device is back online.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Everyone
  - **Where:** Reader → Saved; the bookmark button on Reader posts
  - **Notes:** Needs a WordPress.com account; without one, posts are still saved only on the device. Until the device's saves have been added to the account, the Saved tab keeps showing the device's own list. Saving a post when the account already holds its limit of 1,000 says the limit was reached. Saves past the limit that were made offline or imported stay saved and are added once there's room; a save the account refuses is undone. A one-time dialog on the first save says saved posts sync across devices; it shows even to people who already saw the old "only on this device" dialog. Signing out removes from the device the saved posts the account holds, and keeps the rest; signing back in to the same account adds them to it. A post saved elsewhere can't be opened offline.

- **Stats can chart a year at a time again**
  The Traffic period menu in the redesigned Stats offers a new option, Last 3 years, below Last 12 months. It draws one bar per year, so a site's years can be compared side by side, and the totals and every card below the chart cover the same three years. The old Stats had this as the Years option in its period dropdown; the redesigned Stats had no equivalent until now.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic → period menu
  - **Notes:** The current year's bar covers the year so far, the same way Last 12 months ends on a part-finished month, and the selector's second line names the years ("2024 - 2026") rather than exact dates. The totals above the chart compare the three years against the three before them, not each year against the previous one. Stepping back and forward with the arrows moves three years at a time. Tapping a year's bar selects that whole year, so the cards below the chart cover it; the current year's bar covers the year up to today. The iOS app and the web version offer the same preset.

- **Email login links no longer sign you in to the app**
  Opening a `wordpress://magic-login` or `jetpack://magic-login` link no longer signs the app in to WordPress.com. The app stopped sending these links when its login screens were replaced, so the only links still around come from older app versions. Log in from the app's login screen instead.
  - **Apps:** Both
  - **Type:** Moved
  - **Availability:** Everyone
  - **Where:** Tapping a "log in to the app" link from a WordPress.com login email
  - **Notes:** Older app versions emailed these links from their "Send me a login link" option. The current app logs in through WordPress.com's own login page instead.

- **WordPress.com login only completes logins started in the app**
  Finishing a WordPress.com login now only works for a login started from the app. Starting a new login keeps an earlier one valid for 10 more minutes. Finishing a login the app no longer recognizes — replaced more than 10 minutes ago, already finished, or not started from the app — shows "Your login session has expired. Please try again." instead of a network error. If the login screen is already open, a link the app didn't start is ignored.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Log in → Continue with WordPress.com; Me → Log in to WordPress.com
  - **Notes:** The current login never expires. The 10-minute limit only applies to an earlier login that a newer one replaced, e.g. after "Open in browser" and starting again in the app.

- **Experimental block editor needs an application password on private Atomic sites**
  Opening the experimental block editor on a private or Coming Soon WordPress.com site with hosting features (Atomic) now requires an application password, as it already did for public Atomic sites. The app creates one automatically when the site is selected in My Site, so most people won't notice. If none exists yet, the editor shows "Application Password Required" instead of opening, and choosing Create shows a generic error.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: experimental_block_editor
  - **Where:** Experimental block editor → opening a post or page on a private or Coming Soon Atomic site
  - **Notes:** Customers turn the flag on in Me → App Settings → Experimental Features → Experimental block editor. To recover, switch to another site and back in My Site, which creates the password, then open the post again. Before, the editor opened using the WordPress.com account's sign-in instead of a password for the site. The dialog's text calls the site "self-hosted", and My Site shows "This site is private, so we can't reconnect to it" while no password exists.

- **Authors in Stats list each author's posts again**
  Rows in the redesigned Stats' Authors card, and in its full list, now expand to show that author's posts in the period with the views each one got, and tapping a post opens that post's stats — what the old Stats' Authors block did. An author the Stats API reports no posts for has no chevron and does not react to a tap.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Authors card, and the card's Show all
  - **Notes:** The posts come from the Stats response the card already fetches, so nothing extra is requested. How many posts an author lists is whatever the API returns for the period, and the views under an expanded author can add up to less than the author's own total when the API reports only their top posts.

- **Subscriptions to sites the Reader can't read are listed again**
  A site you subscribe to now appears in your subscriptions even when WordPress.com returns no details for it, which it does for sites it treats as private. Such a subscription used to be left out of the subscribed sites list and of the Reader's site filter, so subscribing to the site looked as if it had silently failed, and entering its address again subscribed a second time instead of saying you were already subscribed.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → Subscriptions → site or tag filter → Manage → Subscribed blogs
  - **Notes:** The subscription was always created on the server; only the app's list left it out. Such a site may be listed with its address as the name and no icon, depending on what WordPress.com returns for it, and opening one may show no posts. A site's header also no longer says "0 subscribers" when the subscriber count isn't known.

- **Reader post screen's bars and sections rebuilt**
  The top bar, the bottom bar (Save, Reblog, Comment, Like), the header above the post and the tags, likes, comments and related posts below it were rebuilt with the app's newer UI toolkit. They look and work as before, with small visual differences: the More menu, the Subscribe button and the "+N" tags chip use the newer styles. When a post is opened from a notification, Back now closes full-screen video first, as it already did when the post was opened from the Reader.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → tap a post; Notifications → tap a new-post notification
  - **Notes:** The post body itself is unchanged.

- **Adding a site you already subscribe to says so**
  Entering a site you already subscribe to now shows "You are already subscribed to this blog" instead of subscribing again.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → Subscriptions → site or tag filter → Manage

- **Previewing a photo picked from the device works again**
  Long-pressing a photo in the device media picker opens a full-screen preview that now shows the image, and it can be pinched to zoom. Before, the preview was a black screen reading "Unable to load media" for every photo.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** My Site → Media → + → Choose from device → long-press an item; also the editor's media picker, and the play overlay on a video
  - **Notes:** Videos and audio from the device preview as before. Documents still show "Unable to load media" in this preview - that is unchanged, there is no document viewer here. The same "Unable to load media" screen reached from long-press in media search (CMM-2379) is a different screen and is not addressed by this.

- **The back arrow stays put while you watch a video in the media viewer**
  In the full-screen media viewer, the top bar with the back arrow now appears and disappears together with the video's playback controls, so it is always there while the controls are. Before, it faded out three seconds after you opened or swiped to a video and tapping the video only toggled the playback controls, which left no way back other than the system back gesture. Photos are unchanged: the top bar still fades out on its own and a tap brings it back.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** My Site → Media → tap a video → tap the preview; also the full-screen preview opened from the media picker and from Reader posts
  - **Notes:** Audio files no longer fade the top bar out either. It stays visible for the whole item, alongside the audio controls, which do not hide on their own.

- **Plain-text (.txt) files can be uploaded as documents**
  On self-hosted and plugin-enabled WordPress.com sites, .txt files can now be selected and uploaded when choosing a document from the device. Before, the file picker showed them greyed out. Uploaded .txt files are also listed with the other documents, so they can be picked again from the media library.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** My Site → Media → + → Choose from device; My Site → Media → Documents; editor → File block → Choose from device or Media Library
  - **Notes:** Other WordPress.com sites still show .txt files greyed out, because WordPress.com only accepts .txt uploads on plugin-enabled sites with plan features activated. A .txt file uploaded from the web shows under Documents once the Media library's All list has loaded it.

- **Posts list shows posts that haven't been uploaded**
  Posts saved on the device that never reached the site, because they were written offline or their upload failed, are reachable from the Posts list again. A banner above the tabs says how many there are ("2 posts haven't been uploaded"); tapping it opens a sheet listing each one with its title and when it was last changed. Tapping a post opens it in the editor. A post whose upload failed reads "Upload failed" and offers Retry.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Sites added with an Application Password; WordPress.com sites behind `Flag: android_wp_rs_wpcom`
  - **Where:** My Site → Posts → banner above the tabs
  - **Notes:** Before, such a post had no row in this list, so once the upload-failure notification was dismissed there was no way back to it. The list says "posts" rather than "drafts" because it also holds posts published or scheduled while offline, which go live once they upload. The banner is hidden while searching, and these posts aren't included in search results. A post being uploaded for the first time isn't counted or listed until the upload fails, so a post written online doesn't show here while it uploads. A post whose upload failed stays listed as failed while it's uploaded again, by Retry or automatically when the device reconnects; until that upload finishes, tapping the post or its Retry closes the sheet and says it's uploading. Retry while offline closes the sheet and says there's no connection. There is no way to delete one of these posts from the list. The sheet doesn't update live while an upload starts, only when one finishes. Pages are unchanged.

- **Reader: Subscriptions no longer opens on a blank page**
  Opening the Reader on Subscriptions when no posts were saved on the device could show a blank page, with no posts, spinner or message, until you switched feeds. It now loads the latest posts. The Blogs and Tags filter chips could also be missing at startup, and now appear.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → Subscriptions
  - **Notes:** It happened intermittently, depending on how fast the app started, and only when the feed had no posts saved on the device.

- **Deleted media no longer stays stuck on "Deleting"**
  On self-hosted sites using the REST API, a deleted media item kept showing a "Deleting" spinner in the Media library even though it had already been removed from the site. It only disappeared after switching tabs or reopening the screen. It now disappears as soon as the delete finishes. A delete that fails part way through a batch no longer leaves the remaining items spinning either — they go back to normal and can be selected again to retry.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** My Site → Media
  - **Notes:** Only self-hosted sites on the REST API were affected by the first problem. WordPress.com and XML-RPC sites already removed the item correctly. Items left spinning after a failed or interrupted delete affected all site types.

- **Select several items at once in the Media library**
  Long-pressing a media item in the Media library starts a selection, and tapping other items adds them to it. A toolbar shows how many are selected and lets you delete them all at once. Before, media could only be deleted one item at a time, from its details screen.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Everyone
  - **Where:** My Site → Media → long-press an item
  - **Notes:** Deleting asks for confirmation first. Items already being deleted can't be selected. Back, or the toolbar's X, leaves the selection. The media type tabs are greyed out while a selection is active, so you finish or leave the selection before changing filter. Media pickers opened from the editor are unaffected.

- **Opening a WordPress.com post link no longer sticks on a spinner**
  Opening a link to a WordPress.com post that isn't already in the Reader (for example `example.wordpress.com/2026/11/01/a-post`) now always shows the post, or an error if it can't be loaded. Before, the post sometimes never appeared and the screen showed a spinner until you left it.
  - **Apps:** Jetpack
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** A WordPress.com post link opened in the app

- **Swiping between media previews shows the next image right away**
  In the full-screen media preview, the images either side of the one you are looking at now start loading before you swipe, so the next one is usually on screen as soon as the swipe finishes. Previously each image only began loading once it became the visible page, showing a spinner first.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** My Site → Media → tap an item → tap the image → swipe left or right
  - **Notes:** Only affects images; audio and video were already prepared ahead of time. Pre-loading reaches one item either side, so a fast swipe through several items can still show a spinner.

- **Experimental block editor uploads follow the Media settings**
  Photos and videos added from the device in the experimental block editor are now resized, compressed, and stripped of location as set in App Settings, as they already were in the classic editors. Before, they uploaded unchanged.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: experimental_block_editor
  - **Where:** Me → App Settings → Media (Optimize Images, Maximum Image Size, Image Quality, Remove location from media, Optimize Videos, Maximum Video Size, Video Quality); experimental block editor → Add media
  - **Notes:** Customers turn the flag on in Me → App Settings → Experimental Features → Experimental block editor. Video optimization stays off unless the user turns it on, as in the classic editors. GIFs always upload unchanged so they keep animating.

- **Reblogging from a site's or tag's post list confirms the result**
  After you reblog a post from a site's or a tag's post list and leave the editor, the post list now shows the editor's result snackbar (for example, that the post was published or saved as a draft), and another when the upload finishes. Previously neither appeared there, though the reblog itself worked.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → tap a site name or a tag → a post's Reblog button → editor → back

- **Reader: a site unblocked on the web shows its posts again in the app**
  If you blocked a site in the app's Reader and later unblocked it on the web, the site's posts now come back the next time the app refreshes the sites you follow. Before, the site was back in your subscriptions but its stream stayed at "This blog is empty" until you logged out and back in.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → Subscriptions, and the unblocked site's stream
  - **Notes:** Unblocking a site on the web subscribes you to it again, and that is how the app finds out. A site you blocked without being subscribed to it comes back only after you subscribe to it, or log out and back in.

- **Reader search reports a subscribe that couldn't start**
  On the Sites tab of Reader search, tapping Subscribe on a site that can't be subscribed to from there now shows the "Unable to subscribe to this blog" message, the same one shown when the request fails. Previously the button just flipped back without saying anything.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → Search → Sites → Subscribe
  - **Notes:** Rare: it happens when the app has the site's feed on record but no feed address for it. Unsubscribing from the same place shows the matching "Unable to unsubscribe from blog" message.

- **AI support chat says up front that you are chatting with AI**
  The support chat now shows a fixed line above the conversation: "You're chatting with AI from WordPress.com Support." It sits outside the scrolling messages, so it stays visible however long the conversation gets, and it is there from the moment the chat opens, before the first reply. It appears in every AI chat, whether newly started or reopened from the list. Once a conversation has been handed to a Happiness Engineer and become a ticket, the ticket view does not show it.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Everyone
  - **Where:** Me → Help & Support → Get help → any AI Assistant conversation; also the older Contact Support chat reached from the post editor
  - **Notes:** Required by the EU AI Act (Art. 50), which asks for this label at the top of the chat rather than in a footer, everywhere in the world. The wording is written by the app, never by the bot, and is translated like any other string; "WordPress.com" in it is not translated. Both apps name WordPress.com, because that is who provides the support, so the Jetpack app says WordPress.com too. It is announced by screen readers along with the rest of the screen, and it wraps onto more lines rather than being cut off at larger text sizes.

- **Inactive sites no longer appear in the site list**
  Sites that WordPress.com reports as inactive, such as a self-hosted Jetpack site whose domain has expired, are no longer listed. Previously they stayed in the list, and removing one with the X button only lasted until the next refresh.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** My Site → site switcher
  - **Notes:** Inactive sites already on the device are removed on the next site refresh. A site that still has unsynced local posts is kept until those are dealt with. This matches what the iOS app and the WordPress.com web dashboard already show.

- **Referrers and Clicks in Stats show each source's icon**
  Rows in the redesigned Stats' Referrers and Clicks cards, and their full lists, now show the site icon the Stats API already reports for the referrer or link, matching the web version. A row the API has no icon for shows none, and its title stays where it was. Expanding a referrer group, such as Search Engines, shows an icon for each entry under it too.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Referrers card and Clicks card, and each card's View all
  - **Notes:** The icons come from the existing Stats response, so nothing extra is fetched. The Search Engines group uses the app's own magnifying-glass icon rather than the one the API points at, which is a web-sized image; this is what the old Stats did too. Entries nested under a link in Clicks have no icon, because the API does not report one for them. When the API does name an icon that then can't be loaded, the row shows a plain globe rather than an empty square.

- **Posts & Pages in Stats shows a thumbnail per row**
  The full Posts & Pages list in the redesigned Stats now draws a small square at the start of each row: the post's featured image, or a glyph telling a post apart from a page when there is no featured image. The old Stats used the same two glyphs, and the web version of this screen shows featured images, so the list now reads the way both of those do. The Posts & Pages card on the main Stats screen is unchanged.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Posts & Pages card → View all
  - **Notes:** The glyph appears immediately and the featured images fill in a moment later, so a row can briefly show a glyph for a post that does have an image. The list can run to hundreds of rows, so images are resolved for the rows you have scrolled to rather than all of them at once. A post whose featured image can't be loaded keeps its glyph rather than showing an empty square. Only posts and pages are looked up; a site's homepage and attachments have no featured image of their own and always show the page glyph. Images are fetched from the site's own REST API, not from Stats, so a site the app can't reach for posts shows glyphs throughout.

- **Post preview works on sites connected with an Application Password**
  On a self-hosted site added with an Application Password, previewing a post no longer fails with "Incorrect username or password". A published post opens straight away, as a visitor sees it; if the site doesn't serve it to visitors, the login page follows. A draft, or any other post the site doesn't serve publicly, shows the site's own login page first; after logging in there the preview loads, and later previews open directly while that login lasts.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Post editor → ⋮ → Preview; Posts → View
  - **Notes:** WordPress only accepts Application Passwords for API requests, so a preview that needs a logged-in reader asks for the account's real password once. Ticking "Remember Me" keeps the login for 14 days; without it, the login lasts until the session ends. Sites added with the account password are unchanged and still log in automatically.

- **Reader comments: replies are written in a sheet**
  The Reader's comments screen was rebuilt. The always-visible comment box at the bottom is now a bar that opens a reply sheet, the same one site comments use, with @-mention suggestions; the full-screen expand button is gone. Closing the sheet with text typed asks whether to save the draft, delete it or keep editing. Tapping Reply under a comment opens the sheet for that comment.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → any post → Comments
  - **Notes:** Drafts typed in the old comment box aren't carried over. Moderating a comment (unapprove, spam, trash) still offers Undo; leaving the screen while Undo is showing now completes the moderation.

- **App Settings grouped into cards**
  App Settings now groups its rows into outlined cards, matching the Me screen.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Me → App Settings; Me → App Settings → Privacy settings

- **Tag and category names no longer come from the wrong site**
  Opening a post or page could show another site's tag and category names, because the names were remembered by term ID alone and those IDs are per site — on a self-hosted site they start at 1, so two sites routinely share them. Saving such a post applied the name that was shown and removed the tag the post really had. Names are now remembered per site.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** My Site → Posts (or Pages) → open a post → the editor, and Post settings → Tags / Categories
  - **Notes:** Needed two sites that share a term ID and a session that had already opened a post on the first of them, since the names are only cached for the session. Switching sites did not clear that cache; pull-to-refresh did, which is why it could look intermittent.

- **Saving posts on a self-hosted site uses the REST API**
  Creating, opening, saving, trashing and restoring a post or page on a self-hosted site added with an application password now goes through the site's own REST API instead of XML-RPC. Sites whose host blocks password-authenticated logins on `xmlrpc.php` — a two-factor plugin is the usual cause — could not save a draft or publish at all; they can now. Media uploads on these sites already worked this way.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** My Site → Posts (or Pages) → the editor → Save/Publish
  - **Notes:** Only affects self-hosted sites signed in with an application password. WordPress.com and Jetpack sites are unchanged, and a self-hosted site without an application password still uses XML-RPC. A conflict with a newer copy on the server is now detected by reading the server's modified date just before saving, rather than by the server refusing the write, so a conflict created in the moment between that read and the save is no longer caught. New tags typed in the editor are created on the site before the post is saved; a tag the site refuses to create, such as one typed by an author whose role cannot add tags, is dropped rather than failing the save, and the post's other tag changes are still saved, while a tag the site reports as already existing is matched to the existing one instead of being dropped. If a tag request fails outright, so the app cannot tell whether the tag exists, the save leaves the post's tags on the site as they were rather than risk removing them. On a site that has turned the trash off, trashing a post deletes it permanently, which is what the site does with any delete and what the app did here before. A tag whose name contains `&`, `<` or `>` now shows the way it was typed rather than in its encoded form, and keeps its place on the post across saves. A child page opened from the Pages list also keeps its parent when saved, instead of moving to the top level. When the app cannot read a post's tag names, it no longer stores the post without them, which would have removed every tag from the post on the next save: opening the post reports an error you can retry, and a list refresh leaves the post showing as it was until a later refresh succeeds.

- **Reader's tabs, filter sheet and interests picker restyled**
  The Reader's Discover sub-tabs (Freshly Pressed, Recommended, Latest), the blog and tag filter sheet, the "Choose your interests" picker, and the author, login-required and comment-notification sheets now use Material 3 components. They work as before: the top bar still hides as you scroll and comes back when you scroll up, the filter sheet still marks the current blog or tag and offers Manage, and the selected Discover tab is still remembered.
  - **Apps:** Jetpack
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader (top bar, Discover tabs, the blog/tag filter); Reader → Discover or Tags → choose interests; Reader → a post → author name (author sheet), or the comments' follow bell (notification sheet); Reader → Reblog with no site of your own
  - **Notes:** Site icons in the filter sheet are now rounded squares, matching Reader search and Manage subscriptions, instead of circles. The "Reblog needs a site" screen keeps its illustration, text and button.

- **Experimental block editor warns before saving while something is still in progress**
  While the experimental block editor has saving locked, most often during a media upload, publishing, updating, submitting, saving a draft or previewing first asks "Your post isn't ready yet", with Keep editing and Continue. Leaving the editor asks the same question, with Keep editing and Leave; Leave closes the editor and saves as usual. If the editor stops working, undo, redo, Code Editor and the Publish or Update button are disabled until it reloads.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: experimental_block_editor
  - **Where:** Experimental block editor → Publish, Update, Submit for review, Save, Preview, back arrow
  - **Notes:** Customers turn the flag on in Me → App Settings → Experimental Features → Experimental block editor. Continuing or leaving mid-upload can save an empty Image block, or a Cover or Media & Text block whose media is a temporary link that doesn't work for readers. Some blocks also lock saving, so the warning can appear with no upload running: the Jetpack Donations block keeps it locked for the session if it can't reach Stripe, for example while offline. Uploads the app tracks itself still show the "You are currently uploading media" toast. The default block editor and the classic editor are unchanged.

- **Related posts are back at the bottom of a Reader post**
  Opening a post in the Reader shows its related posts again — a "More from that blog" list and a "More on WordPress.com" list below the comments — instead of the post ending at the comments. Opening a post also refreshes it from the server again, so its like and comment counts are up to date without pulling to refresh.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → open a post → scroll to the bottom
  - **Notes:** The section has been missing since 26.3.1, so documentation written since then may describe the post detail as having no related posts. It only ever appears for WordPress.com posts — never for RSS/feed posts — and only when WordPress.com has related content to suggest, so a post with no related posts is still normal.

- **Reader's likers list and photo viewer redesigned**
  The Reader's list of people who liked a post has a Material 3 top bar and rows; tapping a liker with a site still opens that site. The full-screen photo viewer still swipes between a post's images, pinches and double-taps to zoom, shows the "1 of 5" count, and hides its toolbar after a few seconds. Pages now slide rather than using the old flow animation, and double-tap zooms straight in to 2.5× and back out instead of stepping through two zoom levels.
  - **Apps:** Jetpack
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Notifications or Activity Log → tap a "like" link in an entry's text, for a post already loaded in the Reader (the likers list); Reader → a post → tap an image (the photo viewer)
  - **Notes:** A zoomed photo pages to the next one only when a drag starts at the photo's edge; a drag that starts by panning stops at the edge. The full-screen video player is unchanged apart from now sending the app's user agent.

- **A post's Stats menu item opens the redesigned Stats**
  Posts → a published post's ⋯ menu → Stats now opens the per-item screen of the redesigned Stats, the same screen a row in Posts & pages opens, instead of the old per-post stats screen. The post's title, chart, totals and calendars are the ones the redesigned Stats shows everywhere else, and its header opens the post itself. A page's Stats menu item, where the Pages list offers one, opens the same screen.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Posts → a published post's ⋯ menu → Stats
  - **Notes:** Only for people on the redesigned Stats; anyone who has switched back to the old Stats keeps the old screen here too. The menu item itself is unchanged, and where it appears differs by app: in Jetpack it still shows only for a published post with no unsynced changes, on a site whose stats you can view; in WordPress it shows only on the newer Posts screen, for a published post on a WordPress.com-connected site whose stats you can view, with no unsynced-changes condition. Opening it for a site other than the one currently selected switches the selected site, as the Stats widgets already do. The Pages list offers a Stats menu item only on sites using the newer Pages screen, so most people see no change there yet.

- **Reader's Manage subscriptions screen redesigned**
  The screen for managing followed tags and blogs has a Material 3 look. The Followed tags and Subscribed blogs tabs still swipe, each row has a Subscribe/Subscribed button, the field for following a tag or URL stays at the bottom, and the + button still opens the topic picker. Searching subscribed blogs now uses a search icon in the top bar on the blogs tab. Errors from the Subscribe buttons in the lists now show as a snackbar instead of a toast.
  - **Apps:** Jetpack
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → Subscriptions → the Blogs or Tags chip → Manage
  - **Notes:** Unsubscribing from a row leaves it in place so it can be re-followed, but only until the list refreshes: the row goes once the screen reloads its lists, for example on returning from a blog preview, after adding a tag or blog, or when a background sync finishes. The old screen behaved the same way.

- **Open a post's likes or comments from its Stats totals**
  The Likes and Comments totals on the top card of the per-item screen in the redesigned Stats screen are now tappable. Likes opens the full list of likers — the same list the likers row above it opens, and the one the Reader and notifications open. Comments opens that post's comments, the threaded comments screen the Reader and notifications open, where you can read, like and reply to them. A total you can open is shown in the same colour as the item's title, so the ones that lead somewhere are visible at a glance.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic → Posts & pages → tap a row (or Show all → tap a row); My Site → Stats → Insights → Latest post
  - **Notes:** A total of zero stays a plain figure and does nothing, since there is nothing to open. Comments is tappable only for the items whose title opens in the Reader: pages and attachments have no Reader representation, and an item that is a draft, scheduled or trashed has no public permalink to open. The Views total is never tappable.

- **Avg. Views Per Day is a calendar grid**
  The Avg. Views Per Day card on the per-item screen in the redesigned Stats screen now draws each year as twelve squares, January to December, shaded by the item's average daily views that month — the same grid the two cards above it use. An Average row under the grid gives the item's average over its whole life. This replaces the list of yearly averages, and it is what wordpress.com shows under "Average per day".
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic → Posts & pages → tap a row (or Show all → tap a row); My Site → Stats → Insights → Latest post
  - **Notes:** The monthly averages are the server's own figures, and they are whole numbers — a month that averaged less than one view a day shows as an empty square, even where Months and Years above shows views for it. Average is the server's figure for an item that spans a single year; over several years the server reports one per year only, so it is worked out as the views the item has had over the days it has existed.

- **Months and Years is a calendar grid**
  The Months and Years card on the per-item screen in the redesigned Stats screen now draws each year as twelve squares, January to December, shaded from pale to solid by how many views that month got — the same grid the Recent Weeks card above it uses. The current year is always shown, even for an item that has had no views this year. A Total row under the grid adds the years up. This replaces the list of year totals.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic → Posts & pages → tap a row (or Show all → tap a row); My Site → Stats → Insights → Latest post
  - **Notes:** The twelve months are drawn as two rows of six, because twelve across leaves each square too narrow to write a figure in on a phone. Months the server left out — including the ones that have not happened yet — are drawn as empty squares, so the columns mean the same month in every year. Each square with views names its month, year and count to a screen reader. The shading scale is shared with Recent Weeks but the two grids are scaled separately, each against its own busiest period.

- **Recent Weeks is a calendar grid**
  The Recent Weeks card on the per-item screen in the redesigned Stats screen now draws each week as a row of seven squares, one per day, shaded from pale to solid by how many views that day got. The busiest day of the range is the darkest square, a "Less … More" key sits under the grid, and a Total row under that adds the weeks up. Each square names its date and view count to a screen reader. This replaces the list of week totals with their week-on-week percentages.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic → Posts & pages → tap a row (or Show all → tap a row); My Site → Stats → Insights → Latest post
  - **Notes:** The weeks start on whichever day your language starts the week on — Sunday in US English, Monday in most of Europe — not on the Monday the server buckets its weeks from. Days that have not happened yet, in the week still running, are drawn as empty squares so the columns line up by weekday; the days at the far end, before the range the server sent, are left blank instead, since the item may well have been read on them. The grid no longer shows each week's own total or its change against the week before; it shows per-day counts, plus one total for the whole range.

- **See who liked a post from its Stats screen**
  The top card of the per-item screen in the redesigned Stats screen now shows the faces of the people who liked the item, with a "46 Likes" row beside them. Tapping that row opens the full list of likers — the same list the Reader and notifications open — where tapping someone shows their profile. The card also now reads "Published <date>" with a small link icon, and the views, likes and comments totals sit under a rule in larger type.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic → Posts & pages → tap a row (or Show all → tap a row); My Site → Stats → Insights → Latest post
  - **Notes:** The likes row appears only for items with at least one like, so never for the site's home page. The faces arrive in a second request after the screen loads; if it fails the row still shows the count, which comes from the stats response. Opened this way the likers list has no post header at the top, because Stats knows only the item's id and like count — the Reader and notifications still show theirs.

- **Per-item Stats screen is laid out in cards**
  The per-item screen in the redesigned Stats screen is now built from the same cards as the rest of Stats, instead of being one flat list on the window background. It has five cards: the item's title, date and totals; the selected day's views with its chart; Recent Weeks; Months and Years; and Avg. Views Per Day. The information shown and what you can do with it are unchanged.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic → Posts & pages → tap a row (or Show all → tap a row); My Site → Stats → Insights → Latest post

- **Reader articles no longer get stuck on a spinner**
  Opening a post in the Reader shows the article text without waiting on a network request for its stylesheet, so a slow or stalled connection no longer leaves a blank body behind a spinner that never stops. The comments snippet, tags and likers below the article also appear as soon as the article itself is on screen, instead of waiting for every embed and iframe in the post to finish loading.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Reader → any post
  - **Notes:** The stylesheet is now bundled with the app rather than fetched from wordpress.com, so the article body renders identically offline and online. Posts that were affected needed the app restarting or the post reopening to recover; that workaround is no longer documented behaviour.

- **Open the post or picture from its Stats screen**
  On the per-item screen in the redesigned Stats screen, the title is shown in the link colour with an arrow icon after it, and tapping anywhere across the title and the publication date below it opens the item: a post opens in the Reader, and a page or a media attachment opens in the browser. Attachments are usually titled with bare numbers, so this is what tells you which picture a row is about.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic → Posts & pages → tap a row (or Show all → tap a row); My Site → Stats → Insights → Latest post
  - **Notes:** The old Stats screen offered the same thing by making the "Showing stats for:" header tappable. The title stays plain and inert, with no arrow, for the site's home page, when WordPress.com supplies no link for the item, and when the item is no longer public — a post that was published, picked up views and was later moved back to a draft or to the trash keeps its view history here, but its link would no longer open.

- **Re-arranged items in the settings screen.**
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Me

- **Stats dates follow the device language, and the date selector names the dates on screen**
  Every date in the redesigned Stats screen is now written in the order the device's language uses — "Aug 11" in US English, "11 Aug" in British English, "2026年8月11日" in Japanese — instead of always day-then-month. This covers the date selector at the top of Traffic, the Views chart's legend and axis labels, the Subscribers chart, the detail screens' subtitles, and the "Best day" and "Today" cards. The date selector also shows the dates a preset covers on a second line, so "Last 7 days" now reads with "Oct 21 - Oct 27, 2026" underneath it.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic (date selector, Views card) and Insights; My Site → Stats → Subscribers
  - **Notes:** A refresh still keeps the period that is selected rather than jumping to today — that is deliberate, and the dates on the selector now make it visible. A span inside one month names the month once where the language allows it ("Jul 28-30", "28-30 Jul") and spells both ends out where it does not ("7月28日 - 7月30日"). Bare years stay as digits in every language.

- **Reader post lists restyled**
  Reader post lists keep their content and actions, but the pieces around the posts have a Material 3 look: the "New posts" pill, the empty-state messages and their buttons, and the Subscribe buttons in the site and tag headers at the top of a blog or tag preview. When a blog or tag preview has no posts, its message now shows below the header instead of over it. A failed Subscribe or Unsubscribe from a site header now shows a snackbar instead of a toast.
  - **Apps:** Jetpack
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → Subscriptions, Discover, Saved, Liked, Lists; tag and blog previews; Reader → Search → Posts
  - **Notes:** Subscribing from a site header shows the same "enable notifications" snackbar as subscribing from a post card. Older posts start loading a few rows before the end of the list rather than at the last row.

- **Archives card in Stats**
  A new Archives card lists the views a site's archive pages received, grouped by what they archive: search terms, categories, tags, authors, dates, errors, aggregated, "other", and one "Taxonomies" group for the site's custom taxonomies. Each group expands to show the individual pages, and tapping one opens it in the browser. Taxonomies expands one level further — a row per custom taxonomy, which expands to that taxonomy's terms. The card is not shown by default — add it from "Add card" at the bottom of the Traffic tab.
  - **Apps:** Both
  - **Type:** New
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic → Add card → Archives
  - **Notes:** Groups are ranked by total views, as are the pages within a group. The card lists ten pages under each group; "Show All" opens the full Archives screen, where every group can be expanded to its whole list, itself capped at 100 pages per group — a site with thousands of search terms sees its busiest ones, not all of them. The card requests the same amount of data as the Traffic page on the web, so its numbers match what a customer sees there; "Show All" asks for everything and so can report a higher total for the same group and period.

- **Referrers card shown by default in Stats**
  The redesigned Stats screen shows the Referrers card under Posts & pages without having to add it. Sites that already had the new Stats screen customised get the card added once, in the same position; removing it afterwards sticks.
  - **Apps:** Both
  - **Type:** Changed
  - **Availability:** Flag: android_new_stats
  - **Where:** My Site → Stats → Traffic
  - **Notes:** Anyone who had already added Referrers themselves keeps it where they put it, and no other card is moved or restored.

- **"Remove location from media" removes all GPS EXIF data**
  With the setting on, uploaded images no longer keep any GPS EXIF data. Previously it blanked only latitude, longitude, altitude and GPS time, so tags such as destination coordinates, place name, compass direction and speed still reached the server.
  - **Apps:** Both
  - **Type:** Fixed
  - **Availability:** Everyone
  - **Where:** Me → App Settings → Remove location from media
  - **Notes:** Doesn't yet cover images added with the block editor's Upload button, or HEIC/HEIF files. Location stored in XMP metadata, as written by apps like Lightroom and Photoshop, is not removed.

- **Reader search redesigned**
  Reader search has a new layout: the search field sits in the top bar, recent searches show as one list as you type (each with a delete button, plus "Clear search history" at the end), and the Posts and Sites tabs appear as soon as a search is submitted. A failed post search now shows "Unable to perform search" in the Posts tab instead of a blank screen.
  - **Apps:** Jetpack
  - **Type:** Changed
  - **Availability:** Everyone
  - **Where:** Reader → Search
  - **Notes:** Recent searches are filtered by what has been typed so far. Clearing the search field returns to the recent searches. The Posts and Sites tabs each keep their scroll position when switching between them.
