# Second Brain: DESIGN.md

The look and feel of the app, written for AI agents and anyone adding screens. It follows **Obsidian Craft** (inspired by Linear and Raycast): calibrated cool-slate surfaces (`#0a0b0e` obsidian canvas and layered `#13161d` cards in dark mode; `#f7f8fa` daylight slate and crisp white cards in light mode), hairline `1px` borders with subtle top specular edges, one precision cobalt accent, architectural corners, frosted sticky headers with unified Search + Voice + Ask Claude chrome, and round ticks. Every value lives as a CSS variable in the **Obsidian Craft layer** near the end of `<style>` in `index.html`. Use the variables and never hard-code colours.

## Colours

| Role | Variable | Light | Dark |
|---|---|---|---|
| Page canvas | `--bg` | `#f7f8fa` | `#0a0b0e` |
| Sidebar rail | `--side` | `#eff1f5` | `#0e1015` |
| Cards | `--card` | `#ffffff` | `#13161d` |
| Elevated pop-ups / active segments | `--elevated` | `#ffffff` | `#1a1e28` |
| Recessed inputs | `--field` | `#f9fafb` | `#0d0f14` |
| Text / titles | `--text` / `--ink` | `#181a20` / `#0c0e13` | `#e6e8ee` / `#f7f8fb` |
| Secondary text | `--muted` | `#5a6270` | `#9198a6` |
| Hints, placeholders | `--faint` | `#858d9c` | `#656c7c` |
| Hairline | `--line` | `rgba(15,23,42,.08)` | `rgba(255,255,255,.078)` |
| Stronger border | `--line-2` | `rgba(15,23,42,.14)` | `rgba(255,255,255,.135)` |
| Soft surface / segmented track | `--secondary` | `#e8ecf2` | `#1c202a` |
| Hover / selected row | `--hover` / `--active` | `rgba(15,23,42,.042 / .072)` | `rgba(255,255,255,.048 / .088)` |
| Accent (precision cobalt) | `--accent` | `#2563eb` | `#3b82f6` |
| Accent tint (chosen chip, selection, AI highlight) | `--sel` | `rgba(37,99,235,.10)` | `rgba(59,130,246,.16)` |
| Danger / success / warning | `--red` / `--green` / `--warning` | `#dc2626` / `#16a34a` / `#d97706` | `#ef4444` / `#22c55e` / `#f59e0b` |

Tags use a soft label palette: `--c-<colour>` is the background and `--t-<colour>` is the text, for gray, blue, green, orange, red, purple and yellow.

Appearance supports `Auto` (follows `prefers-color-scheme`), `Light`, and `Dark` via `data-theme="light|dark"` on `<html>` (persisted in `second-brain-theme`).

## Type
- **Geist** and **Inter** (`--font-sans`) with optical sizing enabled; **Geist Mono** (`--mono`) for times, keyboard shortcuts, and inline code tokens (`white-space: nowrap`).
- Page title: `28px` (`30px` Home greeting), weight `650`, letter-spacing `-0.032em`. Section headings: `14.5px`, weight `600`. Body: `14px`, weight `400`. Sidebar: `13px`, weight `500`. Section labels: `10.5px–11px`, weight `600`, sentence case. Tabular figures (`font-variant-numeric: tabular-nums`) on all counters, hours, times, and metrics.

## Shape and depth
- Architectural corners: `--r-xs` `5px` (tags), `--r-sm` `7px` (small buttons, filter chips, nav items), `--r` `9px` (buttons, inputs), `--r-lg` `12px` (pop-ups, toasts, capture bars), `--r-xl` `14px` (cards, lanes, `.sb-card` sections).
- Cards use `--card-shadow` (crisp subtle hairline in light mode; subtle top specular highlight `inset 0 1px 0 rgba(255,255,255,.055)` + dark elevation in dark mode). Interactive cards elevate to `--lift` on hover. Pop-ups, the drawer, and toasts use `--shadow`.
- Sticky top bar (`#topbar`), drawer header (`.dr-top`), and phone tab bar (`#tabbar`) use frosted translucent backdrop blur.

## Shell & Responsive Architecture
- **Desktop (`>= 901px`)**: Compact `242px` sidebar rail (`+ Capture` and `Ask Claude` quick actions, collapsible groups, pinned bottom `Archive`, `Notifications`, `Settings & data`, and `Auto / Light / Dark` theme switcher — fits `900px` height cleanly). Frosted `#topbar` hosts breadcrumbs + unified `Search or jump… Ctrl K`, Voice mic, and `Ask Claude` triggers (no floating bottom-right corner FABs covering cards).
- **Tablet (`761px – 900px`)**: Sidebar collapses to a slide-over drawer with a dimmed `#sb-scrim` backdrop and visible `«` close button. Kanban board adapts to 3 fluid columns with zero horizontal overflow.
- **Phone (`<= 760px`)**: Persistent bottom `#tabbar` (`Home`, `My Day`, `Calendar`, `Tasks`, `More`), topbar hosts compact `40×40` Search, Voice, and Ask Claude buttons (zero floating FAB occlusion over forms/buttons), `>= 38px` touch targets on controls, scroll-faded filter/tab bars, and desktop-only shortcut hints (`.kb-hint`) hidden.

## Components
- **Primary button**: crisp cobalt `.btn.primary` (`9px` radius), white text, subtle top specular highlight. Use only one per area.
- **Secondary & ghost buttons**: elevated `.btn` with `--line-2` border; `.btn.ghost` has no border.
- **Destructive actions**: quiet `.btn.ghost.danger` by default; turns solid `.btn.danger` only when armed for confirmation.
- **Segmented controls** (`.ai-switch`, `.md-segs`, `.sb-theme`): `--secondary` track with an elevated `--card` / `--elevated` active segment.
- **Filter chips**: `.fchip` outline pill/chip (`7px` radius); chosen state uses `--sel` fill with `--accent` text.
- **Page header**: `38px` tinted icon tile (`.ph-emoji`), tight heading, and muted description.
- **Drawer properties**: grouped inside a rounded `--card` with hairline row dividers.

## Do / Don't
- Do keep cobalt blue for primary actions, links, active states, and AI triggers only.
- Do use company colours only for the small dots, progress bars, and straight vertical accents (`.row.coline::before`) that identify a company.
- Don't use pure `#000000` backgrounds, neon/purple-on-dark glows, heavy drop shadows, or floating corner buttons that overlap inputs.
- Don't uppercase body labels or let short inline code tokens break mid-word.
- The tailored CV (`.cvdoc`) has its own print layout and is **not** part of this theme.
