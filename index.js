import { registerPlugin } from '@capacitor/core';

/**
 * MonitorPlugin — JS-мостик к нативному Android-сервису.
 * Вся логика опроса сайтов и показа уведомлений выполняется в Kotlin
 * (см. android/src/main/java/.../MonitorService.kt), поэтому мониторинг
 * продолжает работать, даже если приложение закрыто/свёрнуто —
 * страница (JS) в этот момент не выполняется, а вот foreground-сервис жив.
 *
 * Методы:
 *  - addSearch({ id, label, source, url, intervalSec }) -> добавляет/обновляет поиск
 *  - removeSearch({ id })
 *  - listSearches() -> { searches: [...] }
 *  - getResults({ searchId? }) -> { items: [...] }  (найденные объявления, новые и уже просмотренные)
 *  - markSeen({ itemId })
 *  - markAllSeen({ searchId })
 *  - start() / stop() -> включает/выключает foreground-сервис целиком
 *  - requestNotificationPermission()
 */
const MonitorPlugin = registerPlugin('MonitorPlugin');

export default MonitorPlugin;
