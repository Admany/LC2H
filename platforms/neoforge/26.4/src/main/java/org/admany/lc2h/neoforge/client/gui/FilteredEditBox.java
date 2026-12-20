package org.admany.lc2h.neoforge.client.gui;

import java.util.function.Predicate;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

public class FilteredEditBox extends EditBox {
    private Predicate<String> filter = value -> true;

    public FilteredEditBox(Font font, int x, int y, int width, int height, Component message) {
        super(font, x, y, width, height, message);
    }

    public void setFilter(Predicate<String> filter) {
        this.filter = filter == null ? value -> true : filter;
    }

    @Override
    public void insertText(String text) {
        String before = this.getValue();
        super.insertText(text);
        if (!this.filter.test(this.getValue())) {
            this.setValue(before);
        }
    }
}