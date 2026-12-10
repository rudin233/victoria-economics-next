package com.bbmurloc.victoriaeconomics.probe;

import java.util.List;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

@JeiPlugin
public final class ProbeJeiPlugin implements IModPlugin {
    private static final RecipeType<Example> TYPE = RecipeType.create(AcceptanceProbe.ID, "synthetic", Example.class);

    @Override
    public ResourceLocation getPluginUid() {
        return TYPE.getUid();
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        IDrawable icon = registration.getJeiHelpers().getGuiHelper().createDrawableItemStack(Items.BLUE_DYE.getDefaultInstance());
        registration.addRecipeCategories(new Category(icon));
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        registration.addRecipes(TYPE, List.of(new Example(
                Items.BLUE_GLAZED_TERRACOTTA.getDefaultInstance(), Items.BLUE_DYE.getDefaultInstance())));
    }

    private record Example(ItemStack input, ItemStack output) {}

    private record Category(IDrawable icon) implements IRecipeCategory<Example> {
        @Override
        public RecipeType<Example> getRecipeType() {
            return TYPE;
        }

        @Override
        public Component getTitle() {
            return Component.literal("VE INIT-08 display probe");
        }

        @Override
        public IDrawable getIcon() {
            return icon;
        }

        @Override
        public int getWidth() {
            return 92;
        }

        @Override
        public int getHeight() {
            return 26;
        }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, Example example, IFocusGroup focus) {
            builder.addInputSlot(12, 5).addItemStack(example.input());
            builder.addOutputSlot(62, 5).addItemStack(example.output());
        }
    }
}
