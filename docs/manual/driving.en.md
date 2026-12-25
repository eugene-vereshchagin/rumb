---
title: "At the wheel: the {ui:app_profile_moving} profile"
description: "A profile for the road, the {ui:app_style_road} style, location from a GPS receiver or a phone, track recording."
weight: 65
---

## Profiles {#profiles}

Two profiles: {ui:app_mode_default} and {ui:app_profile_moving}. Switch with the profile icon button next to the menu or Ctrl+P. Per profile: map style and settings, theme, units, widgets, buttons, following your position, label language by country. Shared: interface language, folders, proxy, location source.

When first switched on, {ui:app_profile_moving} takes the current settings and changes:

- the {ui:app_style_road} style, labels 20 % larger;
- course up, your position at the bottom of the screen, auto zoom by speed;
- the screen stays on while the map follows your position;
- day and night switch automatically, the compass is always visible;
- widgets: speed, elevation, time, battery, GPS, your coordinates.

Track recording can start by itself when you switch to {ui:app_profile_moving}: the “Start recording in the {ui:app_profile_moving} profile” switch in the record button's window (off by default, needs a location source).

{{< shot file="moving-profile" title="{ui:app_profile_moving}" >}}{{< /shot >}}

## The {ui:app_style_road} style {#road-style}

Built on top of the standard OsmAnd style, not from scratch: the standard one is updated along with OsmAnd. Roads and labels are easier to see: small places (shops, offices, sports, memorials) are hidden until zoom 15, food, pharmacies and ATMs until zoom 13. What stays: fuel and charging stations, water, toilets, parking, lodging, viewpoints, sights, peaks.

## Where the location comes from {#location}

{ui:shared_string_settings} → {ui:app_cfg_location} → source:

- **gpsd** — if it is already running;
- **NMEA over the network** — phone apps that share GPS over Wi-Fi (for example, gpsdRelay);
- **USB receiver** — `/dev/ttyACM0`;
- **Android phone (adb)** — over USB or adb over Wi-Fi; nothing to install on the phone, but some map app has to keep its GPS on;
- **simulation** along your own track — to test without a receiver.

Panning the map with the mouse stops following; “My position” brings it back.

## A mark from the road {#quick-mark}

On the phone and the head unit there is the “Mark place (GPS)” quick action: one tap, no questions. The point is placed by GPS, not by the map centre, and goes into the “To sort from the road” folder. More in the [Android](/docs/android/#quick-mark) section.

{{< see-also "features#driving" "docs/screen-and-buttons" "docs/tracks" >}}
