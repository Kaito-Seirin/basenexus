package com.basenexus.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

public class BaseModuleItem extends Item {
    public enum ModuleType {
        OVERDRIVE("Овердрайв: +70% реген щита и усиление", "Накапливает шкалу перегрева"),
        CRYO("Крио-контур: -50% нагрева, урон Spore и защита от Безумия", "Расход FE; несовместим с Климатом"),
        CLIMATE("Климат-контроль Cold Sweat: комфортные 22°C", "Расход FE за игрока; несовместим с Крио"),
        RANGE("Усилитель поля: +6 блоков к радиусу защиты", "Увеличивает зону патрулирования периметра"),
        BACKUP_CHARGE("Резервный конденсатор: питает шлюз и турели 30с", "Срабатывает только при пробитии щита"),
        EMERGENCY("Аварийный протокол: крио-волна и 5с защиты при <15% HP", "Расходуется; вызывает Перегрузку (-50% регена)"),
        AUTO_DESTRUCT("Авто-ликвидация: запуск при пробитии щита и HP <1%", "Необратимо уничтожает Ядро без ручного запуска"),
        STEALTH("Стелс-поле: скрывает купол от врагов на дистанции", "-25% макс. HP щита, +20% расход FE"),
        THORNS("Электро-шипы: ответный разряд и отбрасывание атакующих", "+15% расход FE"),
        NANOREPAIR("Нано-ремонт: авто-восстановление HP Ядра за счёт FE", "-20% реген щита во время ремонта"),
        DRONE_BAY("Ангар дронов: +2 дрона-строителя к лимиту Ядра", "+30% расход FE"),
        SHIELD_CAP("Усиление щита: +35% к макс. прочности щита", "-15% реген щита"),
        ENERGY_OPT("Оптимизатор энергии: -25% расход FE, +30% ёмкость FE", "-10% реген щита"),
        WIRELESS_CHARGE("Беспроводная зарядка: заряжает FE-предметы союзников в куполе", "+20% расход FE");

        public final String desc;
        public final String penalty;

        ModuleType(String desc, String penalty) {
            this.desc = desc;
            this.penalty = penalty;
        }
    }

    private final ModuleType type;

    public BaseModuleItem(ModuleType type) {
        super(new Properties().stacksTo(1));
        this.type = type;
    }

    public ModuleType getModuleType() {
        return type;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("+ " + type.desc).withStyle(ChatFormatting.GREEN));
        if (!type.penalty.isEmpty()) {
            tooltip.add(Component.literal("- " + type.penalty).withStyle(ChatFormatting.RED));
        }
    }
}
