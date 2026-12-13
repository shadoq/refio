Build a small operating system that runs in the browser, in a single self-contained file (no external libraries, no image files, no network). Give it your
own name and visual style; do not imitate an existing operating system's branding.

Core:
- A boot screen with a short animated start sequence, then a login screen. On first start the user
  creates an account (name and password, stored hashed in localStorage).
- A desktop with icons for apps and files, selectable wallpapers (generated in code), and a context
  menu (new folder, new text file, refresh, settings).
- A window manager: windows can be dragged, resized from edges and corners, minimized, maximized,
  restored, closed, snapped to the left or right half by dragging to the screen edge, and brought to
  the front on click. Several windows of different apps can be open at once.
- A taskbar with a start menu (app list with search), buttons for open windows, a clock, and a
  notification area with toast notifications.
- A shared hierarchical file system persisted in localStorage, with folders, text files, images and
  a trash. Every app reads and writes the same file system.
- Keyboard shortcuts: switch windows, close the active window, open the start menu.

Apps, each in its own window:
- File manager: folder tree, icon and list views, create, rename, copy, move (also by drag and
  drop), delete to trash and restore, open a file in the right app by double click.
- Notepad: open, edit and save text files, save as, find, word count, unsaved-changes warning.
- Terminal: `help`, `ls`, `cd`, `pwd`, `cat`, `mkdir`, `touch`, `rm`, `mv`, `cp`, `echo` with `>`
  and `>>`, `clear`, `date`, `whoami`, `open <file>`, command history with arrow keys and Tab
  completion of paths; it works on the same file system.
- Paint: brush, line, rectangle, ellipse, fill, eraser, colors and sizes, undo, save the image into
  the file system.
- Calculator: standard and scientific modes, keyboard input.
- Image viewer: opens images saved by Paint, zoom, next and previous, slideshow.
- Music player: a few melodies generated with the Web Audio API, playlist, play, pause, next,
  volume, and a live visualizer.
- Settings: wallpaper, light and dark theme, accent color, icon size, change password; changes apply
  to the whole system at once.
- Task manager: running apps with fake CPU and memory use, end task, and a live usage chart.
- A small game of your own design.

Everything persists across a page reload: files, settings, and which windows were open with their
positions. A "log out" and a "shut down" option in the start menu.

Deliver the one file `mini_os_{{MODEL_ID}}_01.html`.
