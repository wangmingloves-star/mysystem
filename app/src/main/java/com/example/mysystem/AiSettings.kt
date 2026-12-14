package com.example.mysystem

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun AiSettings(db: AppDb) {
    val profile=remember(LocalRevision.current){db.list("user_profile_settings").single()}
    val secrets=remember(db){NativeSecrets(db.context)}
    val scope=rememberCoroutineScope()
    val notice=LocalNotice.current
    var editing by remember{mutableStateOf(false)}
    var key by remember{mutableStateOf("")}
    var hasKey by remember{mutableStateOf(runCatching{!secrets.read("deepseek_api_key").isNullOrBlank()}.getOrDefault(false))}
    var waiting by remember{mutableStateOf(false)}
    Section("DeepSeek 可选 AI 引擎") {
        StatusPill(if(hasKey)"✓ 已加密保存 API Key" else "未配置 Key（默认使用本地 88 卡池）",
            if(hasKey) JournalPalette.pine else JournalPalette.muted,if(hasKey) JournalPalette.pineSoft else JournalPalette.surfaceWarm)
        DetailLine("当前模型 / 接口","${profile["model"]} · ${profile["base_url"]}")
        Text("密钥仅保存在你设备本机的系统加密凭据库中，仅在你点击「AI 定制」或「AI 反馈」时直连官方接口。",
            fontSize=12.sp,color=JournalPalette.muted)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            PanelButton("设置 API Key","key_outlined",!waiting){editing=true}
            PanelButton("测试 DeepSeek 连接","bolt_outlined",!waiting){
                waiting=true
                scope.launch {
                    try {
                        val card=AiClient(db).adventures("平稳","5m","any","连通性自检",emptyList()).first()
                        notice("✓ DeepSeek 连接正常！示例奇遇：「${card.title}」")
                    } catch(e:CancellationException){throw e} catch(e:Exception){
                        val hint=when((e as? AiException)?.reason){
                            AiFailure.missingKey->"请先点击「设置 API Key」填入你的 DeepSeek 密钥"
                            AiFailure.timeout->"连接超时，请检查当前网络"
                            AiFailure.invalidConfig->"Base URL 或模型名称格式有误"
                            AiFailure.network->"网络不可达，离线状态下系统会自动使用 88 张本地冒险卡"
                            else->"接口返回错误，请核对 API Key 余额或有效性"
                        }
                        notice("操作未完成 · $hint")
                    } finally{waiting=false}
                }
            }
        }
    }
    if(editing) PanelDialog("设置 DeepSeek API Key","保存",{key="";editing=false},{
        runCatching { secrets.write("deepseek_api_key",key.trim()) }.onSuccess { hasKey=key.isNotBlank();key="";editing=false }
            .onFailure {notice("操作未完成 · 密钥保存失败")}
    }){
        OutlinedTextField(key,{key=it},Modifier.fillMaxWidth(),label={Text("密钥 sk-...（留空保存可清除本机密钥）")},
            shape=panelShape,colors=panelInputColors(),visualTransformation=PasswordVisualTransformation(),singleLine=true)
    }
}