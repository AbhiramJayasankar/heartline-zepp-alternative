# Design assets in the app

Every picture the app's pages draw on, where it came from, and its licence. Add a line here for any new one.

| Asset | What it is | Source | Licence |
|---|---|---|---|
| `android/app/src/main/res/drawable-nodpi/{sea,heart,activity,sleep}_*.webp`, `watch_studio_fabric.webp` | 1280 px wide rendered scenes at the top of Today, Heart, Activity, Sleep and the Watch page, picked by the day's data (`Pictures` in `ui/components/TodayHeartScenes.kt`) | Rendered for Heartline in Blender Cycles from the procedural scenes in `tools/render/` (no outside textures or models) | Part of this repository, under its licence |
| `android/app/src/main/res/drawable-nodpi/{tree,stones}_*.webp`, `clouds.webp`, `lighthouse.webp`, `observatory.webp`, `gym.webp` | 1280 px wide rendered scenes for Health age, Stress, blood oxygen and temperature, AI insights, Trends and workouts; the tree and the stones change with your numbers | Rendered for Heartline in Blender Cycles from the procedural scenes in `tools/render/nature/` and `tools/render/places/` (no outside textures or models) | Part of this repository, under its licence |
| Page scenes (`ui/components/Scenery.kt`) | The day sky and sun arc, night sky and moon, ECG paper and trace, and contour map | Drawn in code from the theme's colours; no image files | Part of this repository, under its licence |

No stock photos or third-party images are used on the pages. The watch picture on the Watch page (the Amazfit render) is
kept off the repository on purpose and stays on the owner's computer.
