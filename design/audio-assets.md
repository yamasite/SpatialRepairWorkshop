# 音频资源

本次音频全部为原创合成，无外部录音或第三方音乐素材。生成脚本为 `tools/generate_workshop_audio.py`，22050 Hz、16 bit PCM。

| 资源 | 用途 | 播放方式 |
| --- | --- | --- |
| radio_clear | 84 BPM、约 23 秒的柔和键盘旋律与低音伴奏 | 立体声 MediaPlayer 循环，音量 0.32 |
| radio_noise | 低通静电声 | 单声道 SoundPool 循环，音量 0.13 |
| lamp_hum | 低频接触故障声 | 单声道循环，音量 0.11 |
| lamp_ready | 轻微通电底声 | 单声道循环，音量 0.045 |
| clock_slow | 不均匀机械节拍 | 单声道循环，随校准改变播放速度 |
| clock_ready | 木质与金属交替的规律滴答 | 单声道循环，音量 0.24 |
| repair_success | 三音柔和短铃 | 一次播放，音量 0.30 |
| repair_failure | 两次轻敲提示 | 一次播放，音量 0.28；300 ms 节流 |

长音乐使用异步准备的 MediaPlayer，避免 SoundPool 的短音频容量限制。短提示最多叠加两条；切换主题和应用暂停会停止循环，暂停同时清理短提示，销毁释放播放器与 SoundPool。

生成记录保存在 `design/verification/audio-generation.json`，包含解码格式、峰值、RMS 与循环边界差值。这些检查不证明头显上的听感；设备播放状态与错误日志须另行检查，主观音量和听感仍需实际试听。

港口工单使用 `tools/generate_harbor_foley.py` 生成空转、泄力倒滑、受力收线、调台和接触中断的近场声音。收音机验收成功时优先播放 5.701 秒的原创港口潮讯，短暂降低音乐音量。`harbor_bulletin.m4a` 为即梦普通话配音，后期使用窄频滤波与轻微底噪。
