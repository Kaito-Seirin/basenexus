import argparse
import os
import subprocess
import sys
import tempfile
from pathlib import Path

FFMPEG_BIN = r"C:\Users\drago\AppData\Local\Microsoft\WinGet\Packages\Gyan.FFmpeg_Microsoft.Winget.Source_8wekyb3d8bbwe\ffmpeg-9.1-full_build\bin"
os.environ["PATH"] = FFMPEG_BIN + os.pathsep + os.environ.get("PATH", "")
os.environ["COQUI_TOS_AGREED"] = "1"

ROOT = Path(__file__).resolve().parent.parent
REFS_DIR = ROOT / "tools" / "voice_refs"
VOICE_BASE = ROOT / "src" / "main" / "resources" / "assets" / "basenexus" / "voice"

# 13 clips already ingested from user-uploaded Fish Audio files
INGESTED = {
    ("en", "arm"), ("en", "t120"), ("en", "t90"), ("en", "t60"), ("en", "t30"),
    ("en", "t15"), ("en", "detonate"), ("en", "abort"), ("en", "abort_damage_report"),
    ("ru", "arm"), ("ru", "t120"), ("ru", "t90"), ("ru", "t60"),
}

INFECTED_CLIPS = {
    "anom_hive_surge",
    "infected_liquidation_start",
    "infected_t60",
    "infected_t30",
    "infected_t10",
    "infected_detonate",
}

SCRIPTS = {
    # Self-Destruct (10 clips)
    "arm": {
        "ru": "Опасность. Критическая дестабилизация центрального кристалла. Запущен протокол самоликвидации ядра. Всему персоналу — немедленно покинуть периметр.",
        "en": "Danger. Primary resonance crystal destabilized. Nexus Core self-destruct sequence engaged. All personnel, evacuate the perimeter immediately.",
    },
    "t120": {
        "ru": "Опасность. До подрыва реактора — две минуты. Зафиксирован перегрев магнитного удержания.",
        "en": "Danger. Two minutes to core detonation. Magnetic containment thermal limit exceeded.",
    },
    "t90": {
        "ru": "Опасность. Девяносто секунд. Расплав первичного силового контура. Началась деградация решётки купола.",
        "en": "Danger. Ninety seconds remaining. Primary power conduit meltdown detected. Shield lattice degrading.",
    },
    "t60": {
        "ru": "Опасность. Шестьдесят секунд до взрыва. Резонанс кристалла выходит из-под контроля. Ручная отмена ещё доступна на терминале.",
        "en": "Danger. Sixty seconds to detonation. Crystal resonance surging beyond control. Manual abort remains available at terminal.",
    },
    "t30": {
        "ru": "Критическая опасность. Тридцать секунд. Разрушение контуров стабилизации. Энергия сбрасывается в магистральные кабели. Срочно в укрытие.",
        "en": "Critical danger. Thirty seconds. Stabilizer rings fracturing. Excess plasma venting into grid lines. Seek immediate shelter.",
    },
    "t15": {
        "ru": "Критическая опасность. Пятнадцать секунд. Точка невозврата пройдена. Блокировка терминала.",
        "en": "Critical danger. Fifteen seconds. Point of no return reached. Abort sequence locked.",
    },
    "final_countdown": {
        "ru": "Коллапс купола. Десять. Девять. Восемь. Семь. Шесть. Пять. Четыре. Три. Два. Один.",
        "en": "Shield lattice collapse. Ten. Nine. Eight. Seven. Six. Five. Four. Three. Two. One.",
    },
    "detonate": {
        "ru": "Критическая опасность. Полный расплав ядра. Детонация.",
        "en": "Critical danger. Total core meltdown. Detonation.",
    },
    "abort": {
        "ru": "Протокол прерван оператором. Сброс давления в камере кристалла. Ядро переведено на аварийное остывание.",
        "en": "Sequence aborted by operator. Venting crystal chamber pressure. Core entering emergency thermal cooldown.",
    },
    "abort_damage_report": {
        "ru": "Аварийное остывание завершено. Оплавлены кольца стабилизации. Щит заблокирован до ручного ремонта ядра.",
        "en": "Cooldown complete. Stabilizer rings fused. Shield generator locked until manual core repair.",
    },
    # Live Telemetry Diagnostics (7 clips)
    "diag_coolant_dry": {
        "ru": "Опасность. Резервуар модуля охлаждения пуст. Циркуляция хладагента остановлена.",
        "en": "Danger. Cooling unit reservoir depleted. Coolant circulation halted.",
    },
    "diag_crystal_critical": {
        "ru": "Опасность. Микротрещины в ядре реактора. Целостность кристалла ниже тридцати пяти процентов.",
        "en": "Danger. Structural fractures in reactor core. Crystal integrity below thirty-five percent.",
    },
    "diag_shield_low": {
        "ru": "Опасность. Перегрузка эмиттеров купола. Заряд защитного поля на исходе.",
        "en": "Danger. Dome emitters overloading. Defensive barrier charge critical.",
    },
    "diag_conduit_lava": {
        "ru": "Опасность. Дуговой пробой магистрали. Силовые линии плавятся от сверхтока.",
        "en": "Danger. Grid arc flash detected. Main power lines melting under surge load.",
    },
    "diag_turrets_offline": {
        "ru": "Опасность. Боевые турели обесточены. Сектор обороны не отвечает.",
        "en": "Danger. Perimeter turrets unpowered. Defense grid unresponsive.",
    },
    "diag_drone_down": {
        "ru": "Потеряна связь с бортом Нексуса. Зафиксирован аварийный радиомаяк чёрного ящика.",
        "en": "Drone telemetry lost. Emergency black box transponder detected.",
    },
    "diag_kinetic_stall": {
        "ru": "Падение входной мощности. Остановлен привод кинетического генератора.",
        "en": "Input power drop. Kinetic generator drive shaft stalled.",
    },
    # Standard Core, Defense & Evacuation (12 clips)
    "shield_collapse": {
        "ru": "Критическая опасность. Пробой фазового купола. Эмиттеры щита выведены из строя.",
        "en": "Critical danger. Phase dome shattered. Shield emitters knocked offline.",
    },
    "overload_warning": {
        "ru": "Опасность. Перегрев активной зоны ядра. Требуется подача воды в контур охлаждения.",
        "en": "Danger. Core active zone overheating. Coolant injection required immediately.",
    },
    "blackout": {
        "ru": "Опасность. Полная потеря питания. Резервуары энергии пусты. Все контуры базы отключены.",
        "en": "Danger. Total grid blackout. Core energy reserves depleted. All base circuits offline.",
    },
    "breakers_restored": {
        "ru": "Подача энергии стабилизирована. Силовые автоматы включены. Резонанс ядра в норме.",
        "en": "Power flow stabilized. Main breakers engaged. Core resonance nominal.",
    },
    "siege_engage": {
        "ru": "Опасность у периметра. Включён режим осады. Турели работают в экономном контуре.",
        "en": "Perimeter danger. Siege mode engaged. Turrets operating on limited thermal loop.",
    },
    "overdrive_siege": {
        "ru": "Боевой форсаж активирован. Ограничители реактора сняты. Максимальная мощность на щит и вооружение.",
        "en": "Overdrive protocol engaged. Core limiters bypassed. Maximum power routed to shield and weapons.",
    },
    "core_upgrade_start": {
        "ru": "Начата перестройка кристаллической матрицы ядра. Не прерывайте подачу энергии.",
        "en": "Core crystal matrix reconstruction initiated. Maintain uninterrupted power supply.",
    },
    "core_upgrade_complete": {
        "ru": "Перестройка матрицы завершена. Ядро вышло на новый уровень мощности.",
        "en": "Matrix reconstruction complete. Core operating at upgraded tier capacity.",
    },
    "decon_start": {
        "ru": "Гермозатворы закрыты. Подача антисептического реагента. Ожидайте конца продувки.",
        "en": "Airlock sealed. Dispersing bio-sterilizing agent. Stand by for purge completion.",
    },
    "decon_complete": {
        "ru": "Биосканирование чистое. Споровые патогены уничтожены. Шлюз открыт.",
        "en": "Bio-scan clear. Spore pathogens neutralized. Airlock unlocked.",
    },
    "ark_inbound": {
        "ru": "Принят аварийный маяк. Тяжёлый эвакуационный борт Ковчег заходит на посадку. Удерживайте точку.",
        "en": "Distress beacon locked. Heavy extraction transport Ark on approach vector. Hold landing zone.",
    },
    "ark_liftoff": {
        "ru": "Фиксация экипажа подтверждена. Форсаж двигателей. Ковчег уходит из опасной зоны.",
        "en": "Crew lock confirmed. Thrusters at full burn. Ark departing danger zone.",
    },
    # Grid Faults, Bio-Anomalies & Artifacts (6 clips)
    "err_pole_overload": {
        "ru": "Опасность в энергосети. Прогорание изоляторов опоры. Линия аварийно разомкнута.",
        "en": "Danger. Power grid fault. Relay pole insulators overheating. Line breaker tripped.",
    },
    "err_mycelium_cable": {
        "ru": "Биологическая опасность. Мицелий пробил изоляцию силового кабеля. Утечка тока. Обесточьте линию перед выжиганием.",
        "en": "Biological danger. Mycelium intrusion inside power cable insulation. Current leak detected. De-energize line before thermal purge.",
    },
    "anom_vivarium_breach": {
        "ru": "Критическая опасность. Разрушена капсула вивария. Заражённый образец прорвал карантин.",
        "en": "Critical biological danger. Vivarium containment shattered. Infected specimen loose inside base.",
    },
    "anom_hive_surge": {
        "ru": "Опасность... Нарушена мембрана щита... Чужак режет живую сеть... Рой, защитить узел!",
        "en": "Danger... Shield membrane torn... Intruder severing the living grid... Swarm, defend the node!",
    },
    "art_phoenix": {
        "ru": "Активирован протокол Феникс. Слепок памяти ядра сохранён. Запуск термической зачистки биомассы.",
        "en": "Protocol Phoenix engaged. Core memory imprinted. Initiating thermal biomass incineration.",
    },
    "art_emergency_fe": {
        "ru": "Разряд аварийного конденсатора. Импульс высокой мощности принят в контур.",
        "en": "Emergency spark capacitor discharged. High-voltage pulse absorbed into circuit.",
    },
    # Infected Proto-Core (5 clips)
    "infected_liquidation_start": {
        "ru": "Опасность... Код ликвидации введён в нервный узел... Дестабилизация биокристалла... Девяносто секунд... Разорвите оператора!",
        "en": "Danger... Liquidation code injected into neural core... Bio-crystal destabilizing... Ninety seconds... Tear the operator apart!",
    },
    "infected_t60": {
        "ru": "Опасность... Шестьдесят секунд... Расплав хитинового контура... Нам больно...",
        "en": "Danger... Sixty seconds... Chitin conduit melting... It burns us...",
    },
    "infected_t30": {
        "ru": "Критическая опасность... Тридцать секунд... Связь с Проторазумом горит... Вы сгорите вместе с нами...",
        "en": "Critical danger... Thirty seconds... Proto-mind link burning... You will burn with us...",
    },
    "infected_t10": {
        "ru": "Коллапс биокупола... Десять. Девять. Восемь. Семь. Шесть. Пять. Четыре. Три. Два. Один.",
        "en": "Bio-dome collapse... Ten. Nine. Eight. Seven. Six. Five. Four. Three. Two. One.",
    },
    "infected_detonate": {
        "ru": "Полный распад узла... Рой... всё... помнит...",
        "en": "Total node rupture... The Hive... remembers...",
    },
}


def ffprobe_duration(path: Path) -> float:
    out = subprocess.check_output(
        ["ffprobe", "-v", "error", "-show_entries", "format=duration",
         "-of", "default=noprint_wrappers=1:nokey=1", str(path)],
        text=True
    ).strip()
    return float(out)


def build_atempo_chain(ratio: float) -> str:
    parts = []
    r = ratio
    while r > 2.0:
        parts.append("atempo=2.0")
        r /= 2.0
    while r < 0.5:
        parts.append("atempo=0.5")
        r /= 0.5
    parts.append(f"atempo={r:.4f}")
    return ",".join(parts)


def postprocess_wav(raw_wav: Path, out_wav: Path, clip_id: str, lang: str) -> None:
    is_infected = clip_id in INFECTED_CLIPS
    if is_infected:
        base_af = (
            "silenceremove=start_periods=1:start_threshold=-45dB:stop_periods=-1:stop_duration=0.12:stop_threshold=-45dB,"
            "highpass=f=150,lowpass=f=3600,asetrate=24000*0.89,aresample=16000,"
            "aecho=0.8:0.75:40|85:0.35|0.20,loudnorm=I=-14:TP=-1"
        )
    else:
        base_af = (
            "silenceremove=start_periods=1:start_threshold=-45dB:stop_periods=-1:stop_duration=0.12:stop_threshold=-45dB,"
            "highpass=f=160,lowpass=f=4400,aecho=0.85:0.82:45:0.18,loudnorm=I=-14:TP=-1"
        )

    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", str(raw_wav), "-af", base_af,
         "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", str(out_wav)],
        check=True
    )

    dur = ffprobe_duration(out_wav)
    target_dur = None
    if clip_id in ("final_countdown", "infected_t10") and not (9.5 <= dur <= 9.9):
        target_dur = 9.7
    elif clip_id == "t15" and lang == "ru" and dur > 4.85:
        target_dur = 4.75

    if target_dur is not None:
        ratio = dur / target_dur
        tempo_chain = build_atempo_chain(ratio)
        tmp_wav = out_wav.with_suffix(".tmp.wav")
        subprocess.run(
            ["ffmpeg", "-y", "-loglevel", "error", "-i", str(out_wav),
             "-af", f"{tempo_chain},loudnorm=I=-14:TP=-1",
             "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", str(tmp_wav)],
            check=True
        )
        tmp_wav.replace(out_wav)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--force", action="store_true", help="Overwrite even already-ingested Fish Audio clips")
    args = parser.parse_args()

    import torch
    from TTS.api import TTS

    device = "cuda" if torch.cuda.is_available() else "cpu"
    print(f"[XTTS] Loading xtts_v2 on device={device} (FP32)...", flush=True)
    tts = TTS("tts_models/multilingual/multi-dataset/xtts_v2").to(device)

    refs = {
        "ru": [str(REFS_DIR / "ref_ru_1.wav"), str(REFS_DIR / "ref_ru_2.wav")],
        "en": [str(REFS_DIR / "ref_en_1.wav"), str(REFS_DIR / "ref_en_2.wav")],
    }

    with tempfile.TemporaryDirectory() as tmpdir:
        tmp_path = Path(tmpdir)
        generated = 0
        skipped = 0
        for clip_id, langs in SCRIPTS.items():
            for lang in ("ru", "en"):
                if not args.force and (lang, clip_id) in INGESTED:
                    skipped += 1
                    continue
                out_dir = VOICE_BASE / lang
                out_dir.mkdir(parents=True, exist_ok=True)
                out_wav = out_dir / f"{clip_id}.wav"
                raw_wav = tmp_path / f"{lang}_{clip_id}_raw.wav"
                text = langs[lang]
                print(f"[XTTS] Generating {lang}/{clip_id}.wav ...", flush=True)
                tts.tts_to_file(
                    text=text,
                    speaker_wav=refs[lang],
                    language=lang,
                    file_path=str(raw_wav),
                    temperature=0.35,
                    speed=0.95,
                )
                postprocess_wav(raw_wav, out_wav, clip_id, lang)
                generated += 1

    print(f"[XTTS] Done! Generated={generated}, Skipped(FishAudio)={skipped}", flush=True)


if __name__ == "__main__":
    main()
