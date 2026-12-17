package com.opvi.theholekeepsgettingbigger.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.opvi.theholekeepsgettingbigger.HoleConfig;
import com.opvi.theholekeepsgettingbigger.HoleEffects;
import com.opvi.theholekeepsgettingbigger.HoleStage;
import com.opvi.theholekeepsgettingbigger.HoleStages;
import com.opvi.theholekeepsgettingbigger.TheHole;
import com.opvi.theholekeepsgettingbigger.TheHoleKeepsGettingBigger;
import com.opvi.theholekeepsgettingbigger.content.ModBlocks;
import com.opvi.theholekeepsgettingbigger.content.ModItems;
import com.opvi.theholekeepsgettingbigger.content.ModRecipes;
import com.opvi.theholekeepsgettingbigger.content.ModStructures;
import com.opvi.theholekeepsgettingbigger.content.ModTriggers;
import com.opvi.theholekeepsgettingbigger.content.TransformRecipe;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * {@code /thehole}: commands for trying out the mod's content. Requires op (permission level 2).
 * <pre>
 * /thehole                              list these commands
 * /thehole item &lt;item&gt;                  give yourself one of the mod's items
 * /thehole block &lt;block&gt;                place one of the mod's blocks 2 blocks in front of you
 * /thehole recipe unlock &lt;recipe&gt;       unlock a recipe in your recipe book
 * /thehole recipe transform             apply a thehole:transform recipe to the item in your hand
 * /thehole structure &lt;template&gt;         place a structure template 25 blocks in front of you
 * /thehole advancement grant &lt;id&gt;       grant one of the mod's advancements
 * /thehole advancement trigger &lt;event&gt;  fire the thehole:hole_event trigger for yourself
 * /thehole flag set|clear &lt;flag&gt;        set or clear one of this world's story flags
 * /thehole flag list                    list the story flags that are set
 * /thehole status                       the hole's size and what it is doing or waiting for
 * /thehole stage list                   the hole's stages, and which it has passed
 * /thehole effect open|resume           play one of the hole's rumbles
 * </pre>
 */
public final class TheHoleCommand {
    private static final String MODID = TheHoleKeepsGettingBigger.MODID;

    private static final SuggestionProvider<CommandSourceStack> ITEMS = (ctx, builder) ->
        SharedSuggestionProvider.suggestResource(ModItems.ITEMS.getEntries().stream().map(DeferredHolder::getId), builder);
    private static final SuggestionProvider<CommandSourceStack> BLOCKS = (ctx, builder) ->
        SharedSuggestionProvider.suggestResource(ModBlocks.BLOCKS.getEntries().stream().map(DeferredHolder::getId), builder);
    private static final SuggestionProvider<CommandSourceStack> RECIPES = (ctx, builder) ->
        SharedSuggestionProvider.suggestResource(ctx.getSource().getServer().getRecipeManager().getRecipes().stream()
            .map(recipe -> recipe.id().identifier()).filter(TheHoleCommand::isOurs), builder);
    private static final SuggestionProvider<CommandSourceStack> TEMPLATES = (ctx, builder) ->
        SharedSuggestionProvider.suggestResource(ModStructures.templates(ctx.getSource().getLevel()), builder);
    private static final SuggestionProvider<CommandSourceStack> ADVANCEMENTS = (ctx, builder) ->
        SharedSuggestionProvider.suggestResource(ctx.getSource().getServer().getAdvancements().getAllAdvancements().stream()
            .map(AdvancementHolder::id).filter(TheHoleCommand::isOurs), builder);

    /** Flags the hole's stages need that aren't set yet. */
    private static final SuggestionProvider<CommandSourceStack> STAGE_FLAGS = (ctx, builder) ->
        SharedSuggestionProvider.suggest(HoleStages.all().stream().flatMap(stage -> stage.requires().stream())
            .filter(flag -> !hole(ctx).storyFlags.contains(flag)).distinct(), builder);
    private static final SuggestionProvider<CommandSourceStack> SET_FLAGS = (ctx, builder) ->
        SharedSuggestionProvider.suggest(hole(ctx).storyFlags, builder);

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(literal("thehole")
            .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
            .executes(TheHoleCommand::help)
            .then(literal("item")
                .then(argument("item", IdentifierArgument.id()).suggests(ITEMS)
                    .executes(TheHoleCommand::giveItem)))
            .then(literal("block")
                .then(argument("block", IdentifierArgument.id()).suggests(BLOCKS)
                    .executes(TheHoleCommand::placeBlock)))
            .then(literal("recipe")
                .then(literal("unlock")
                    .then(argument("recipe", IdentifierArgument.id()).suggests(RECIPES)
                        .executes(TheHoleCommand::unlockRecipe)))
                .then(literal("transform")
                    .executes(TheHoleCommand::transformHeldItem)))
            .then(literal("structure")
                .then(argument("template", IdentifierArgument.id()).suggests(TEMPLATES)
                    .executes(TheHoleCommand::placeStructure)))
            .then(literal("advancement")
                .then(literal("grant")
                    .then(argument("advancement", IdentifierArgument.id()).suggests(ADVANCEMENTS)
                        .executes(TheHoleCommand::grantAdvancement)))
                .then(literal("trigger")
                    .then(argument("event", StringArgumentType.word())
                        .executes(TheHoleCommand::fireTrigger))))
            .then(literal("flag")
                .then(literal("set")
                    .then(argument("flag", StringArgumentType.word()).suggests(STAGE_FLAGS)
                        .executes(ctx -> setFlag(ctx, true))))
                .then(literal("clear")
                    .then(argument("flag", StringArgumentType.word()).suggests(SET_FLAGS)
                        .executes(ctx -> setFlag(ctx, false))))
                .then(literal("list")
                    .executes(TheHoleCommand::listFlags)))
            .then(literal("status")
                .executes(TheHoleCommand::status))
            .then(literal("stage")
                .then(literal("list")
                    .executes(TheHoleCommand::listStages)))
            .then(literal("effect")
                .then(literal("open").executes(ctx -> playEffect(ctx, HoleEffects.Kind.OPEN)))
                .then(literal("resume").executes(ctx -> playEffect(ctx, HoleEffects.Kind.RESUME)))));
    }

    private static int help(CommandContext<CommandSourceStack> ctx) {
        String[] lines = {
            "/thehole item <item> - give yourself one of the mod's items",
            "/thehole block <block> - place a block 2 blocks in front of you",
            "/thehole recipe unlock <recipe> - unlock a recipe",
            "/thehole recipe transform - transform the item in your hand",
            "/thehole structure <template> - place a structure 25 blocks ahead",
            "/thehole advancement grant <id> - grant an advancement",
            "/thehole advancement trigger <event> - fire a hole_event trigger",
            "/thehole flag set|clear <flag> - set or clear a story flag",
            "/thehole flag list - list the story flags that are set",
            "/thehole status - the hole's size and what it's waiting for",
            "/thehole stage list - the hole's stages, and which it has passed",
            "/thehole effect open|resume - play one of the hole's rumbles",
            "Worldgen: /place structure thehole:example_structure, /locate structure thehole:example_structure",
        };
        for (String line : lines) {
            ctx.getSource().sendSuccess(() -> Component.literal(line), false);
        }
        return lines.length;
    }

    private static int placeBlock(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Identifier id = IdentifierArgument.getId(ctx, "block");
        Optional<Block> block = BuiltInRegistries.BLOCK.getOptional(id).filter(found -> isOurs(id));
        if (block.isEmpty()) {
            return fail(ctx, "No block called " + id + " in this mod");
        }
        BlockPos pos = player.blockPosition().relative(player.getDirection(), 2);
        BlockState state = block.get().defaultBlockState();
        if (!player.level().setBlockAndUpdate(pos, state)) {
            return fail(ctx, "Couldn't place " + id + " at " + pos.toShortString());
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Placed " + id + " at " + pos.toShortString()), false);
        return 1;
    }

    private static int giveItem(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Identifier id = IdentifierArgument.getId(ctx, "item");
        Optional<Item> item = BuiltInRegistries.ITEM.getOptional(id).filter(i -> isOurs(id));
        if (item.isEmpty()) {
            return fail(ctx, "No item " + id + " in this mod");
        }
        give(player, new ItemStack(item.get()));
        ctx.getSource().sendSuccess(() -> Component.literal("Gave you " + id), false);
        return 1;
    }

    private static int unlockRecipe(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Identifier id = IdentifierArgument.getId(ctx, "recipe");
        ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE, id);
        if (ctx.getSource().getServer().getRecipeManager().byKey(key).isEmpty()) {
            return fail(ctx, "No recipe " + id);
        }
        player.awardRecipesByKey(List.of(key));
        ctx.getSource().sendSuccess(() -> Component.literal("Unlocked recipe " + id), false);
        return 1;
    }

    private static int transformHeldItem(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            return fail(ctx, "Hold the item to transform in your main hand");
        }
        SingleRecipeInput input = new SingleRecipeInput(held);
        Optional<RecipeHolder<TransformRecipe>> recipe = ctx.getSource().getServer().getRecipeManager()
            .getRecipeFor(ModRecipes.TRANSFORM.get(), input, player.level());
        if (recipe.isEmpty()) {
            return fail(ctx, "No thehole:transform recipe takes " + BuiltInRegistries.ITEM.getKey(held.getItem()));
        }
        ItemStack result = recipe.get().value().assemble(input);
        // Read the name now: give() moves the items into the inventory, leaving this stack empty.
        String resultName = result.getCount() + " " + result.getHoverName().getString();
        held.shrink(1);
        give(player, result);
        ctx.getSource().sendSuccess(() -> Component.literal("Transformed with " + recipe.get().id().identifier() + " into " + resultName), false);
        return 1;
    }

    private static int placeStructure(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = ctx.getSource().getLevel();
        Identifier id = IdentifierArgument.getId(ctx, "template");
        Vec3 look = player.getLookAngle();
        BlockPos pos = player.blockPosition().offset((int) Math.round(look.x * 25), 0, (int) Math.round(look.z * 25));
        if (!ModStructures.place(level, id, pos)) {
            return fail(ctx, "No structure template " + id + " (expected data/" + id.getNamespace() + "/structure/" + id.getPath() + ".nbt)");
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Placed " + id + " at " + pos.toShortString()), false);
        return 1;
    }

    private static int grantAdvancement(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Identifier id = IdentifierArgument.getId(ctx, "advancement");
        MinecraftServer server = ctx.getSource().getServer();
        AdvancementHolder advancement = server.getAdvancements().get(id);
        if (advancement == null) {
            return fail(ctx, "No advancement " + id);
        }
        for (String criterion : advancement.value().criteria().keySet()) {
            player.getAdvancements().award(advancement, criterion);
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Granted advancement " + id), false);
        return 1;
    }

    private static int fireTrigger(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String event = StringArgumentType.getString(ctx, "event");
        ModTriggers.HOLE_EVENT.get().trigger(player, event);
        ctx.getSource().sendSuccess(() -> Component.literal("Fired thehole:hole_event \"" + event + "\""), false);
        return 1;
    }

    private static int setFlag(CommandContext<CommandSourceStack> ctx, boolean set) {
        String flag = StringArgumentType.getString(ctx, "flag");
        if (!HoleStage.isValidFlag(flag)) {
            return fail(ctx, "Flag names use only a-z, 0-9, _ . and -");
        }
        TheHole hole = hole(ctx);
        boolean changed = set ? hole.setFlag(flag) : hole.clearFlag(flag);
        if (!changed) {
            return fail(ctx, "Story flag " + flag + (set ? " is already set" : " isn't set"));
        }
        ctx.getSource().sendSuccess(() -> Component.literal((set ? "Set" : "Cleared") + " story flag " + flag), true);
        return 1;
    }

    private static int listFlags(CommandContext<CommandSourceStack> ctx) {
        TheHole hole = hole(ctx);
        String flags = hole.storyFlags.isEmpty() ? "none" : String.join(", ", hole.storyFlags);
        ctx.getSource().sendSuccess(() -> Component.literal("Story flags set: " + flags), false);
        return hole.storyFlags.size();
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        TheHole hole = hole(ctx);
        HoleConfig.Settings settings = HoleConfig.current();
        List<Component> lines = new ArrayList<>();
        if (!hole.holeGenerated) {
            lines.add(Component.literal("The hole hasn't opened yet. It opens at the next dawn, or with /makehole."));
        } else {
            lines.add(Component.literal("The hole is at " + hole.center().toShortString() + ", radius " + hole.radius() + ", depth " + hole.holeDepth + "."));
            int interval = hole.intervalTicks(settings);
            HoleStage stopped = hole.blockingStage(settings);
            if (hole.scanPhase != TheHole.SCAN_NONE) {
                lines.add(Component.literal("Working out which blocks its last expansion swallowed."));
            } else if (!hole.blocksToRemove.isEmpty()) {
                lines.add(Component.literal("Digging: " + hole.blocksToRemove.size() + " blocks left from its last expansion."));
            } else if (stopped != null && hole.tickCounter >= interval) {
                lines.add(Component.literal("Stopped at stage " + stopped.id() + " (radius " + stopped.radius() + "), "
                    + waitDescription(hole, stopped, true) + "."));
                stopped.hint().ifPresent(hint -> lines.add(Component.literal("Hint: ").append(hint)));
            } else {
                lines.add(Component.literal("Next expansion in about " + Math.max(0, interval - hole.tickCounter) / 20 + " s."));
            }
            HoleStage next = hole.nextStage(settings);
            if (next != null) {
                lines.add(Component.literal("Next stage: " + next.id() + " at radius " + next.radius() + ", " + waitDescription(hole, next, false) + "."));
            }
            lines.add(Component.literal(hole.radius() > settings.fullyDugRadius()
                ? "Past the fully dug radius (" + settings.fullyDugRadius() + "): only chunks that are loaded get dug."
                : "Fully dug out up to radius " + settings.fullyDugRadius() + "."));
        }
        for (Component line : lines) {
            ctx.getSource().sendSuccess(() -> line, false);
        }
        return hole.radius();
    }

    /** How long the hole waits at a stage: "waiting until a, b are set", "... or for 30 s", or "stopping for good". */
    private static String waitDescription(TheHole hole, HoleStage stage, boolean stoppedHere) {
        List<String> missing = stage.missingFlags(hole.storyFlags);
        String prefix = stoppedHere ? "waiting" : "where it waits";
        String flags = missing.isEmpty() ? "" : " until " + String.join(", ", missing) + (missing.size() == 1 ? " is" : " are") + " set";
        if (stage.resumeAfterTicks().isPresent()) {
            int left = stage.resumeAfterTicks().get() - (stoppedHere ? hole.stoppedTicks : 0);
            return prefix + flags + (flags.isEmpty() ? " for " : ", or for ") + Math.max(0, left) / 20 + " s";
        }
        return flags.isEmpty() ? (stoppedHere ? "stopped for good" : "where it stops for good") : prefix + flags;
    }

    private static int listStages(CommandContext<CommandSourceStack> ctx) {
        TheHole hole = hole(ctx);
        HoleConfig.Settings settings = HoleConfig.current();
        List<HoleStage> stages = HoleStages.all();
        if (stages.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No hole stages are loaded: the hole never stops."), false);
            return 0;
        }
        if (settings.stages().isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("Stages are turned off in the config (stagesEnabled): the hole ignores these.")
                .withStyle(ChatFormatting.YELLOW), false);
        }
        MinecraftServer server = ctx.getSource().getServer();
        for (HoleStage stage : stages) {
            String state;
            if (hole.passedStages.contains(stage.id().toString())) {
                state = "passed";
            } else if (stage.id().toString().equals(hole.stoppedAtStage)) {
                state = "stopped here";
            } else if (!hole.isWaitingFor(stage)) {
                state = "flags set";
            } else {
                state = "ahead";
            }
            String needs = stage.requires().isEmpty() ? "no flags" : "needs " + String.join(", ", stage.requires());
            String timer = stage.resumeAfterTicks().map(ticks -> ", or waits " + ticks / 20 + " s").orElse("");
            MutableComponent line = Component.literal(stage.id() + ": radius " + stage.radius() + ", " + needs + timer + " (" + state + ")");
            for (Identifier missing : HoleStages.missingFunctions(server, stage)) {
                line.append(Component.literal(" missing function " + missing).withStyle(ChatFormatting.RED));
            }
            ctx.getSource().sendSuccess(() -> line, false);
        }
        return stages.size();
    }

    private static int playEffect(CommandContext<CommandSourceStack> ctx, HoleEffects.Kind kind) {
        TheHole hole = hole(ctx);
        if (!hole.holeGenerated) {
            return fail(ctx, "The hole hasn't opened yet: open it with /makehole first");
        }
        hole.startEffect(ctx.getSource().getServer().overworld(), kind);
        ctx.getSource().sendSuccess(() -> Component.literal("Playing the hole's " + kind.name().toLowerCase(java.util.Locale.ROOT) + " rumble"), false);
        return 1;
    }

    /** The world's hole, which lives in the Overworld. */
    private static TheHole hole(CommandContext<CommandSourceStack> ctx) {
        return TheHole.get(ctx.getSource().getServer().overworld());
    }

    /** Adds to the player's inventory, dropping whatever doesn't fit. */
    private static void give(ServerPlayer player, ItemStack stack) {
        player.getInventory().placeItemBackInInventory(stack, Prediction.SERVER_ONLY);
    }

    private static boolean isOurs(Identifier id) {
        return id.getNamespace().equals(MODID);
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String message) {
        ctx.getSource().sendFailure(Component.literal(message));
        return 0;
    }

    private TheHoleCommand() {}
}
