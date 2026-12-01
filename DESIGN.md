---
version: alpha
colors:
  ink: "#07182D"
  surface: "#0D2745"
  surface_alt: "#123555"
  line: "#285879"
  accent: "#59C9FF"
  text: "#EAF5FF"
  muted: "#A7BED0"
  success: "#4BE0A1"
  danger: "#FF9A9A"
typography:
  interface:
    fontFamily: "Segoe UI, Arial, sans-serif"
  data:
    fontFamily: "Cascadia Mono, Consolas, monospace"
rounded:
  control: "6px"
spacing:
  compact: "8px"
  section: "22px"
components:
  tray_settings:
    status: "inline, never modal"
---

## Overview

The desktop receiver is a compact navigation instrument for a Windows PC beside a charting display. Its single task is to expose the network receiver state and change UDP/TCP settings without opening a terminal. The signature is a dark-navy instrument panel with a cold cyan signal line, derived from the tray icon rather than a generic black dashboard.

The register is product/tool. Clarity wins over decoration: cyan is reserved for the primary action and focus; green and red are status-only. Do not add gradients, cards inside cards, or marketing copy.

## Colors

`pc/nmea_server.py:TrayReceiverApp.COLORS` is the runtime source of truth. `ink` is the window ground, `surface` the header/footer, `surface_alt` editable controls, `line` control borders, `accent` the primary action and focus, and `text`/`muted` establish hierarchy. Success and failure remain textual as well as colored.

## Typography

Use Segoe UI for labels and actions; use Cascadia Mono only for port values. Russian copy is direct: labels name what users control, and error text says how to correct it.

## Layout

The settings window is deliberately small: identification header, a two-column connection form, persistent inline status, one sentence explaining tray behavior, and actions. `Escape` and window close hide the window without stopping reception; the tray menu provides Settings, Start/Stop, and Exit as keyboard-independent alternatives.

## Elevation & Depth

No decorative shadows. A surface-color change, clear border, and focus color indicate grouping and interaction.

## Shapes

Controls use a restrained 6px radius language. The OS owns the native protocol selector popup; the application owns the closed field styling and all surrounding geometry.

## Components

The tray menu is the canonical access point. Its status item is informational; actions are explicit. The settings form uses inline validation, never a native message dialog. Its footer contains the fixed-palette `Authored by murpiano` component; the complete plaque links to the profile and its cat mark follows the cursor on hover.

## Do's and Don'ts

Do keep the status readable without relying on color and preserve terminal mode for automation. Do not stop reception when the settings window is hidden. Do not put credentials, endpoints, or received NMEA data into the UI by default.
