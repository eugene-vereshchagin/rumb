---
title: "Search"
description: "Search in Russian and Latin script, in your own points and on the map, coordinates and links, search history."
weight: 30
---

The search button on the map or Ctrl+F. The OsmAnd engine searches the downloaded maps, without internet; Rumb added search in Latin script and transliteration.

{{< shot file="search" title="Search" >}}“Kazbegi” typed in Russian finds the streets, a bridge and cafés with Georgian and Latin names.{{< /shot >}}

- **Addresses and places** — in Russian or Latin script. Names are shown in the map's label language.
- **Categories**: “cafe” — every café near the map centre.
- **Coordinates** in any format: degrees, degrees-minutes-seconds, UTM, MGRS, Plus Code, as well as map links.
- **Your own points** — in “Points and tracks”, also in Russian and Latin script.
- An empty query shows frequent **categories** (café, fuel, pharmacy, ATM…) and **recent** places — up to 30; {ui:shared_string_clear} erases them.

The chosen place is marked on the map; from it — {ui:favourites_context_menu_add} or {ui:shared_string_copy} (coordinates).

## Highlight places {#highlight}

All the caves, waterfalls or springs of a country at once, large and with names — without internet, from the downloaded maps. The round torch button at the left edge of the map, or menu → {ui:app_menu_map} → {ui:app_highlight}.

- Pick a type: frequent ones are buttons, any other OSM type is found by search (“windmill”, “glacier”). Up to five at once, each in its own colour.
- Where it is crowded, a coloured dot replaces the icon and the name is hidden; zoom in and they appear. A name in an unfamiliar script is shown in Latin letters.
- Other map icons are hidden meanwhile; to bring them back, turn off {ui:app_hl_dim}.
- **The list** in the left panel: how many were found, names, distance from the map centre. Click a row to see the place, {ui:app_hl_show_all} for all of them. There is {ui:app_hl_named} and a search by name.
- Search the whole country at the map centre or only {ui:app_hl_screen}.
- Tick the ones you want and press {ui:app_hl_save} — they become your points in the chosen folder. Where you already have a point, no second one is made.
- To clear, use {ui:app_hl_clear} in the button's menu or Esc.

You see what is in OSM and in the downloaded map: if part of the country is not downloaded, its places are missing too.

### Photos, articles and places from Wikidata {#wikidata}

Turn on {ui:app_hl_wd} in the highlight list. [Wikidata](https://www.wikidata.org/) is an open database linked to Wikipedia; no key is needed.

- Places missing from OSM have square icons and the note “{ui:app_hl_wd_only}”.
- A place with a photo has a picture icon in the list. Click a place to open its card: photo, description, Wikipedia article, photo author.
- A place is taken to be the same as in OSM if the Wikidata number matches, if it is within 150 m, or if it is within a kilometre and a half and the names share a word. Now and then this is wrong.
- The first time, each type takes up to half a minute. The answer is kept on the computer for 30 days and is available without internet, and so are the photos you have viewed.
- The Wikidata server receives the place type and the area bounds to the nearest degree; your points and tracks are not sent.

### Places from Wikimapia {#wikimapia}

Turn on {ui:app_hl_wm} in the highlight list. It needs a free Wikimapia key: {ui:app_wikimapia_key_enter} right there or in the map layers. The Wikimapia layer itself does not have to be on.

- Places missing from OSM have square icons and the note “{ui:app_hl_wm_only}”. A click opens a card: description, photo and a link to the Wikimapia page.
- Anyone can edit Wikimapia: the type, position and name may be inaccurate.
- Places load in one-degree areas, from the map centre outwards; you see how many are ready. A key is limited to 100 requests in 5 minutes, so a large country does not load at once: {ui:app_hl_wm_more} continues from where it stopped.
- What is loaded is kept on the computer for 30 days and is available without internet, and so are the descriptions you have read.
- The Wikimapia server receives your key, the place type and the area bounds; your points and tracks are not sent.

{{< see-also "docs/map-settings" "docs/points" >}}
