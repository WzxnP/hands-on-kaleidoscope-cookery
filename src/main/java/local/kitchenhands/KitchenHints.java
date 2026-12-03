package local.kitchenhands;

import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.PotBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.SteamerBlock;
import com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.ShawarmaSpitBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.*;
import com.github.ysbbbbbb.kaleidoscopecookery.crafting.serializer.TeapotRecipeSerializer;
import com.pockyl.diegesis.api.client.StationView;
import net.minecraft.network.chat.Component;
import local.kitchenhands.mixin.WokStateAccess;

final class KitchenHints {
    static Component forStation(KitchenHands.Station station, StationView view) {
        var level = view.level();
        var be = level.getBlockEntity(view.pos());
        if (be instanceof PotBlockEntity pot) {
            if (pot.getStatus() == 3 && !pot.hasCarrier()) return hint("pot.burnt");
            if (pot.getStatus() >= 2) {
                if (!pot.hasCarrier()) return hint("pot.serve");
                var options = ((WokStateAccess) pot).kitchenhands$carrier().getItems();
                if (options.length == 0) return hint("pot.container");
                int count = pot.getStatus() == 3 ? 1 : pot.getResult().getCount();
                return Component.translatable("kitchenhands.step.pot.portion", count, options[0].getHoverName());
            }
            if (!pot.hasHeatSource(level)) return hint("heat");
            if (pot.getStatus() == 1) {
                int seconds = (Math.max(0, pot.getCurrentTick()) + 19) / 20;
                int stirs = ((WokStateAccess) pot).kitchenhands$remainingStirs();
                return stirs > 0 ? Component.translatable("kitchenhands.step.pot.stirs", stirs, seconds)
                        : Component.translatable("kitchenhands.step.pot.wait", seconds);
            }
            if (!pot.getBlockState().getValue(PotBlock.HAS_OIL)) return hint("pot.oil");
        } else if (be instanceof ChoppingBoardBlockEntity board && !board.getCurrentCutStack().isEmpty()) {
            if (board.getCurrentCutCount() >= board.getMaxCutCount()) return hint("board.collect");
            return Component.translatable("kitchenhands.step.board.cut", board.getCurrentCutCount(), board.getMaxCutCount());
        } else if (be instanceof StockpotBlockEntity soup) {
            if (soup.getStatus() == 3) return soup.hasLid() ? hint("soup.open") : StockpotServing.hint(view, soup);
            if (soup.getStatus() == 0) return hint("soup.base");
            if (!soup.hasHeatSource(level)) return hint("heat");
            if (!soup.hasLid() && !soup.isEmpty()) return hint("soup.lid");
        } else if (be instanceof TeapotBlockEntity tea) {
            var pouring = StoveKettle.pouringHint();
            if (pouring != null) return pouring;
            var result = tea.getResult();
            if (tea.getStatus() == 2) return Component.translatable(KettleService.available()
                            ? "kitchenhands.step.tea.cups" : "kitchenhands.step.tea.serve",
                    result.getHoverName(), result.getCount());
            if (tea.getTeaFluidId().equals(TeapotRecipeSerializer.EMPTY_TEA_FLUID)) return hint("tea.fill");
            if (tea.getInput().isEmpty() && tea.getStatus() == 0) return hint("tea.add");
            if (!tea.hasHeatSource(level)) return hint("heat");
            long seconds = (Math.max(1, tea.getCurrentTick()) + 19L) / 20;
            return tea.getStatus() == 1 ? Component.translatable("kitchenhands.step.tea.brew", result.getHoverName(), seconds)
                    : Component.translatable("kitchenhands.step.tea.prepare", seconds);
        } else if (be instanceof SteamerBlockEntity steam) {
            var items = steam.getItems();
            for (int i = 0; i < items.size(); i++) {
                if (!items.get(i).isEmpty() && steam.getCookingTime()[i] == -1) return hint("steam.serve");
            }
            if (items.stream().anyMatch(item -> !item.isEmpty()) && !steam.getBlockState().getValue(SteamerBlock.HAS_LID)
                    && !level.getBlockState(view.pos().above()).is(steam.getBlockState().getBlock())) return hint("steam.lid");
        } else if (be instanceof MillstoneBlockEntity mill && !mill.getInput().isEmpty()) {
            if (!mill.hasEntity()) return hint("mill.power");
            return Component.translatable("kitchenhands.step.mill.grinding", mill.getInput().getHoverName());
        } else if (be instanceof ShawarmaSpitBlockEntity spit) {
            var base = spit.getBlockState().getValue(ShawarmaSpitBlock.HALF) == DoubleBlockHalf.UPPER
                    ? view.pos().below() : view.pos();
            if (level.getBlockEntity(base) instanceof ShawarmaSpitBlockEntity lower
                    && level.getBlockEntity(base.above()) instanceof ShawarmaSpitBlockEntity upper
                    && (!upper.cookedItem.isEmpty() || !lower.cookedItem.isEmpty()))
                return Component.translatable("kitchenhands.step.spit.layers", roast(upper), roast(lower));
        }
        return Component.translatable("kitchenhands.hint." + station.path);
    }

    private static Component roast(ShawarmaSpitBlockEntity spit) {
        if (spit.cookedItem.isEmpty()) return hint("spit.empty");
        if (spit.cookTime <= 0) return hint("spit.ready");
        if (!spit.getBlockState().getValue(ShawarmaSpitBlock.POWERED)) return hint("spit.power");
        return Component.translatable("kitchenhands.step.spit.time", (spit.cookTime + 19L) / 20);
    }

    private static Component hint(String operation) {
        return Component.translatable("kitchenhands.step." + operation);
    }

    private KitchenHints() {}
}
