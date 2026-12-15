import { BaseApp } from '@zeppos/zml/base-app'

App(
  BaseApp({
    globalData: {
      lastStatus: null,
      lastAlertedDcfcStage: 0
    },
    onCreate() {
      // Initializes ZML BLE messaging bridge automatically via BaseApp
    },
    onDestroy() {
      // Cleans up messaging resources cleanly
    }
  })
)
