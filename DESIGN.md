# Second Brain: DESIGN.md

The look and feel of the app, written for AI agents and anyone adding screens. It's based on Apple: a soft grey page, white elevated cards with delicate hairlines, one blue accent, pill-shaped buttons, frosted sticky headers, and round ticks. Every value lives as a CSS variable in the **"Apple layer"** near the end of `<style>` in `index.html`. Use the variables and never hard-code colours.

## Colours

| Role | Variable | Light | Dark |
|---|---|---|---|
| Page | `--bg` | `#f5f5f7` | `#000000` |
| Sidebar | `--side` | `#eeeff3` | `#111113` |
| Cards | `--card` | `#ffffff` | `#18181b` |
| Elevated pop-ups / active pills | `--elevated` | `#ffffff` | `#222227` |
| Recessed inputs | `--field` | `#ffffff` | `#101013` |
| Text / titles | `--text` / `--ink` | `#1d1d1f` / `#111113` | `#f2f2f7` / `#ffffff` |
| Secondary text | `--muted` | `#636368` | `#a1a1a8` |
| Hints, placeholders | `--faint` | `#86868b` | `#71717a` |
| Hairline | `--line` | `rgba(0,0,0,.075)` | `rgba(255,255,255,.085)` |
| Stronger border | `--line-2` | `rgba(0,0,0,.13)` | `rgba(255,255,255,.15)` |
| Soft surface / segmented track | `--secondary` | `#e8e8ed` | `#25252b` |
| Hover / selected row | `--hover` / `--active` | `rgba(0,0,0,.042 / .075)` | `rgba(255,255,255,.058 / .105)` |
| Accent (Apple blue) | `--accent` | `#0071e3` | `#0a84ff` |
| Accent tint (chosen chip, focus ring, selection) | `--sel` | `rgba(0,113,227,.12)` | `rgba(10,132,255,.22)` |
| Danger / success | `--red` / `--green` | `#d92d20` / `#1e8e3e` | `#ff453a` / `#30d158` |

Tags use a soft label palette: `--c-<colour>` is the background and `--t-<colour>` is the text, for gray, blue, green, orange, red, purple and yellow.

Appearance supports `Auto` (follows `prefers-color-scheme`), `Light`, and `Dark` via `data-theme="light|dark"` on `<html>` (persisted in `second-brain-theme`).

## Type
- System font (SF Pro on Apple devices, falling back to **Inter** elsewhere) via `--font-sans` with optical sizing enabled. Use Geist Mono (`--mono`) only for times, keys and code.
- Page title: `31px` (`32px` Home greeting), weight `700`, letter-spacing `-0.028em`. Section headings: `15px`, weight `650`. Body: `14px`, weight `400`. Sidebar: `13.5px`, weight `500`. Section labels: `11.5px`, weight `600`, sentence case (never uppercase).

## Shape and depth
- Corners: `--r-xs` 5px (tags), `--r-sm` 8px (small buttons), `--r` 10px (inputs), `--r-lg` 14px (pop-ups, toasts), `--r-xl` 18px (cards, lanes, `.sb-card` sections). Buttons, filter chips and the floating button are pills.
- Cards use `--card-shadow` (crisp subtle hairline + soft shadow in light mode; subtle top specular highlight + dark elevation in dark mode). On hover, interactive cards use `--lift`. Pop-ups, the drawer and toasts use `--shadow`.
- Sticky top bar (`#topbar`), drawer header (`.dr-top`), and phone tab bar (`#tabbar`) use frosted translucent backdrop blur.

## Components
- **Primary button**: blue pill, white text. Use only one per area.
- **Other buttons**: white/elevated pill with a `--line-2` border. **Ghost** buttons have no border.
- **Destructive actions**: quiet `.btn.ghost.danger` by default; turns solid `.btn.danger` only when armed for confirmation.
- **Segmented controls** (`.ai-switch`, `.md-segs`, `.sb-theme`): `--secondary` track with an elevated `--card` / `--elevated` active segment.
- **Filter chips**: outline pill. When chosen: `--sel` fill with blue text.
- **Sidebar**: `--side` rail. The selected row gets an elevated highlight and accent icon.
- **Tabs**: muted text, chosen tab is `--ink` with an `--ink` underline (segmented pill on phone).
- **Checkbox**: round; blue when done.
- **Inputs**: recessed `--field` surface with `--input` hairline; blue border plus a `--sel` ring on focus.
- **Page header**: crisp 42px icon tile (`.ph-emoji` with `--card-shadow` and `--accent` icon), then the title and muted description.
- **Drawer properties**: grouped inside a rounded `--card` with hairline row dividers.

## Do / Don't
- Do keep blue for primary actions, links, focus and "chosen" states only.
- Do use company colours only for the small dots, progress bars, and straight vertical accents (`.row.coline::before`) that identify a company.
- Don't add heavy shadows, gradients or a second accent colour.
- Don't uppercase labels or bold body text.
- The tailored CV (`.cvdoc`) has its own print layout and is **not** part of this theme.
