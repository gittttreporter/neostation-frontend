# LibretroDroid, as NeoStation builds it

[LibretroDroid](https://github.com/Swordfish90/LibretroDroid) at commit
`ff29deb25`, GPL-3.0 (see `LICENSE`). Changes made by NeoStation:

- RetroAchievements (`achievements.cpp`, `Achievements.kt`), through
  [rcheevos](https://github.com/RetroAchievements/rcheevos) (MIT).
- The core's memory map is kept, and its memory can be read.
- oboe, libretro-common and rcheevos are fetched by CMake at pinned commits.
