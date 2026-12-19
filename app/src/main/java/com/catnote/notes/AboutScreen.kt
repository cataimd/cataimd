package com.catnote.notes

/**
 * 关于页：从设置里的「cataimd」点进来。
 * 上半部分是应用介绍文字和作者联系方式，下面贴作者的赞赏码图片。
 */

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

@Composable
fun AboutScreen(nav: MochiNavigator) {
    val uriHandler = LocalUriHandler.current
    MochiCompactTitleScaffold(
        title = "关于",
        navigationIcon = { MochiBackButton(onClick = { nav.pop() }) },
    ) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(32.dp))
            Text(
                "cataimd",
                style = MochiTheme.textStyles.headlineMedium,
                color = MochiTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "本地离线笔记 · v1.0",
                style = MochiTheme.textStyles.subhead,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(28.dp))
            // 介绍文字逐行居中（Mochi 的 Text 没有对齐参数，就一行一行放）
            listOf(
                "由小猫咪开发",
                "开源免费",
                "喜欢这个应用的话可以给小猫咪加小鱼干呀喵~",
            ).forEach {
                Text(
                    it,
                    style = MochiTheme.textStyles.body.copy(textAlign = TextAlign.Center),
                    color = MochiTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "撸猫：3812218080@qq.com",
                style = MochiTheme.textStyles.subhead,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            // GitHub 地址：点击用系统浏览器打开
            Text(
                "github地址：https://github.com/cataimd/cataimd",
                style = MochiTheme.textStyles.subhead,
                color = MochiTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(MochiRoundedRectangle(10.dp))
                    .clickable { uriHandler.openUri("https://github.com/cataimd/cataimd") }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            Spacer(Modifier.height(12.dp))
            MochiButton(
                onClick = { nav.push("onboarding") },
                style = MochiButtonStyle.Tonal,
            ) {
                Text("使用引导")
            }
            Spacer(Modifier.height(24.dp))
            // 赞赏码图片（放在 drawable-nodpi，原图显示不缩放失真）
            Image(
                painter = painterResource(R.drawable.donate_qr),
                contentDescription = "赞赏码",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .clip(MochiRoundedRectangle(20.dp)),
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}
