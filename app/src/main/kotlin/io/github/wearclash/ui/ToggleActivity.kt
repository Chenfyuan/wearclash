package io.github.wearclash.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.widget.Toast
import io.github.wearclash.profile.ProfileStore
import io.github.wearclash.vpn.ClashVpnService
import io.github.wearclash.vpn.CoreState

/** 磁贴点按后打开的透明页面：切换开关就关掉。需要授权或导入时转去主界面。 */
class ToggleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when {
            CoreState.isOn -> ClashVpnService.stop(this)
            !ProfileStore.hasProfile(this) -> {
                Toast.makeText(this, "先导入配置", Toast.LENGTH_SHORT).show()
                startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, "import"))
            }
            VpnService.prepare(this) != null ->
                startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, "start"))
            else -> ClashVpnService.start(this)
        }
        finish()
    }
}
