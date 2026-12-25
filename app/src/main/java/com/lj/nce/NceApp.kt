package com.lj.nce

import android.app.Application
import com.lj.nce.di.AppContainer

class NceApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // 内置练习数据首次导入 —— 后台跑，不阻塞首屏
        container.builtinHomeworkImporter.ensureImported()
    }
}
