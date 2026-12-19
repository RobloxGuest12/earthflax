# Creating worlds

Two places to build: **in-game** and **Studio**. Both edit the same
world model (bricks, terrain, spawn points, checkpoints) and save to the
same `.efworld` / `.efx` formats documented in [formats.md](formats.md).

## In-game building (home menu 1 → Play)

- Toggle build mode with **B**.
- **Left click** places the brick under the cursor; **right click**
  deletes; **middle click** picks an existing brick's look.
- **1–8** choose a material, **C** cycles the brick color, **[`** `]`
  cycles the shape, **Shift + [`** `]` or **-** **=** resizes.
- **R** rotates the brick being placed; outside build mode **R**
  respawns you at the spawn point.
- The world grid-snaps placements; terrain heights the ground beneath
  you.
- Save (from the pause menu or server command `save`) writes the world
  to disk so your bricks survive the session.

## Studio (home menu 6 → Studio)

Studio has a 3D OpenGL viewport and is a console editor with a full undo/redo stack:

- **New / open / save** `.efx` projects (new projects ask for a name,
  start from a template — sandbox, baseplate, etc. — and let you pick
  the game mode: obby, tycoon, racing, survival, adventure, …).
- **Place / delete / rotate / resize bricks** with colors and materials
  from the asset palette, grid-snapped.
- **Edit terrain**, raise/lower the grid, add **spawn points** and
  **checkpoints**.
- **Undo / redo** every editing action.
- **Playtest**: saves the project, then launches the game client against
  that world so you can walk around what you just built.

## World rules

- World size 16–1024 blocks; up to 6000 bricks; 64 checkpoints; terrain
  up to 64 blocks high.
- The baseplate is a studded slab under the play field; its color and the
  time of day are per-world settings.
- Every world has exactly one spawn point; checkpoints let gameplay
  (obby, adventure) send you back on a fall.

## Sharing

Saved worlds are just JSON files — copy an `.efworld` or `.efx` folder
to another machine and load it. Optional community sharing (a central
library) is on the roadmap and is never required.
