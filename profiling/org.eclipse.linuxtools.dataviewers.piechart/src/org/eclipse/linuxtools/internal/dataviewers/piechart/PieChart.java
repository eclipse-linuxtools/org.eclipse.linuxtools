/*******************************************************************************
 * Copyright (c) 2012, 2026 IBM Corporation and others.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *     IBM Corporation - Renato Stoffalette Joao <rsjoao@br.ibm.com>
 *******************************************************************************/
package org.eclipse.linuxtools.internal.dataviewers.piechart;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.linuxtools.dataviewers.piechart.IColorsConstants;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.PaintEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swtchart.Chart;
import org.eclipse.swtchart.IAxis;
import org.eclipse.swtchart.IBarSeries;
import org.eclipse.swtchart.ICircularSeries;
import org.eclipse.swtchart.ISeries;
import org.eclipse.swtchart.ITitle;
import org.eclipse.swtchart.LineStyle;
import org.eclipse.swtchart.Range;
import org.eclipse.swtchart.extensions.charts.InteractiveChart;
import org.eclipse.swtchart.model.Node;

/**
 * A chart showing one pie per x-axis category, side by side. Each pie is drawn by a separate
 * SWTChart {@link Chart} holding a single PIE series, placed in this chart's plot area. The data
 * stays in this chart as invisible bar series (one per slice), so the legend, the x-axis
 * categories and their range keep working as for any other chart.
 */
public class PieChart extends InteractiveChart {

    private static final String PIE_SERIES_ID = "pie"; //$NON-NLS-1$
    private static final String FONT = "Arial"; //$NON-NLS-1$

    private Color[] customColors = null;

    private final Composite pieArea;
    private final List<Chart> pies = new ArrayList<>();
    /** Index of the category shown by the first pie in {@link #pies}. */
    private int firstPie;
    private Range shownRange;
    private boolean updateScheduled;

    private final Listener mouseForwarder = this::forwardMouseEvent;

    public PieChart(Composite parent, int style) {
        super(parent, style);
        // Hide all original axes, including their grid which would show between the pies
        for (IAxis axis : getAxisSet().getAxes()) {
            axis.getTitle().setVisible(false);
            axis.getTick().setVisible(false);
            axis.getGrid().setStyle(LineStyle.NONE);
        }
        pieArea = (Composite) getPlotArea().getControl();

        addPaintListener(this::paintPieChart);

        IAxis xAxis = getAxisSet().getXAxis(0);
        xAxis.enableCategory(true);
        xAxis.setCategorySeries(new String[] { "" }); //$NON-NLS-1$
    }

    /**
     * Sets the custom colors to use.
     * @param customColors The custom colors to use.
     * @since 2.0
     */
    public void setCustomColors(Color[] customColors) {
        this.customColors = customColors.clone();
    }

    /**
     * Add data to this Pie Chart. We'll build one pie chart for each value in the array provided. The val matrix must
     * have an array of an array of values. Ex. labels = {'a', 'b'} val = {{1,2,3}, {4,5,6}} This will create 3 pie
     * charts. For the first one, 'a' will be 1 and 'b' will be 4. For the second chart 'a' will be 2 and 'b' will be 5.
     * For the third 'a' will be 3 and 'b' will be 6.
     * @param labels The titles of each series. (These are not the same as titles given to pies.)
     * @param val New values.
     */
    public void addPieChartSeries(String[] labels, double[][] val) {
        setSeriesNames(val[0].length);
        for (ISeries<?> s : this.getSeriesSet().getSeries()) {
            this.getSeriesSet().deleteSeries(s.getId());
        }

        int size = Math.min(labels.length, val.length);
        for (int i = 0; i < size; i++) {
            IBarSeries<?> s = (IBarSeries<?>) this.getSeriesSet().createSeries(ISeries.SeriesType.BAR, labels[i]);
            s.setXSeries(val[i].clone());
            if (customColors != null) {
                s.setBarColor(customColors[i % customColors.length]);
            } else {
                s.setBarColor(new Color(IColorsConstants.COLORS[i % IColorsConstants.COLORS.length]));
            }
            // The pies are drawn by the child charts; the bar series only feed the legend.
            s.setVisible(false);
        }
        updatePies();
    }

    /**
     * Sets this chart's category names such that the number of names
     * is equal to the number of pies. This method will only make changes
     * to category series if they are not already properly set.
     * @param numExpected The number of pies / the expected number of category names.
     */
    private void setSeriesNames(int numExpected) {
        IAxis xAxis = getAxisSet().getXAxis(0);
        if (xAxis.getCategorySeries().length != numExpected) {
            String[] seriesNames = new String[numExpected];
            for (int i = 0, n = Math.min(xAxis.getCategorySeries().length, numExpected); i < n; i++) {
                seriesNames[i] = xAxis.getCategorySeries()[i];
            }
            for (int i = xAxis.getCategorySeries().length; i < numExpected; i++) {
                seriesNames[i] = ""; //$NON-NLS-1$
            }
            xAxis.setCategorySeries(seriesNames);
        }
    }

    /**
     * Given a set of 2D pixel coordinates (typically those of a mouse cursor), return the
     * index of the given pie's slice that those coordinates reside in.
     * @param pieIndex The index of the pie to get the slice of.
     * @param x The x-coordinate to test, relative to this chart.
     * @param y The y-coordinate to test, relative to this chart.
     * @return The slice that contains the point with coordinates (x,y), or -1 if there is none.
     * @since 2.0
     */
    public int getSliceIndexFromPosition(int pieIndex, int x, int y) {
        int index = pieIndex - firstPie;
        if (index < 0 || index >= pies.size()) {
            return -1;
        }
        Chart pie = pies.get(index);
        ISeries<?> series = pie.getSeriesSet().getSeries(PIE_SERIES_ID);
        if (!(series instanceof ICircularSeries<?> circular)) {
            return -1;
        }
        Point p = getDisplay().map(this, pie.getPlotArea().getControl(), x, y);
        Node node = circular.getPieSliceFromPosition(p.x, p.y);
        if (node == null || node == circular.getRootNode()) {
            return -1;
        }
        return Integer.parseInt(node.getId());
    }

    /**
     * Given a pie and one of its slices, returns the size of the slice as a percentage of the pie.
     * @param pieIndex The index of the pie to check.
     * @param sliceIndex The slice of the pie to get the percentage of.
     * @return The percentage of the entire pie taken up by the slice.
     * @since 2.0
     */
    public double getSlicePercent(int pieIndex, int sliceIndex) {
        double max = 0;
        ISeries<?>[] series = getSeriesSet().getSeries();
        for (int i = 0; i < series.length; i++) {
            max += series[i].getXSeries()[pieIndex];
        }
        return series[sliceIndex].getXSeries()[pieIndex] / max * 100;
    }

    /**
     * Shows one pie for each category in the x-axis range, creating or disposing child charts as
     * needed, and fills them with the current data.
     */
    private void updatePies() {
        if (isDisposed()) {
            return;
        }
        ISeries<?>[] series = getSeriesSet().getSeries();
        IAxis xAxis = getAxisSet().getXAxis(0);
        String[] names = xAxis.getCategorySeries();
        Range range = xAxis.getRange();
        shownRange = range;

        int first = 0;
        int count = 0;
        if (series.length > 0) {
            first = Math.max(0, (int) range.lower);
            int last = Math.min(names.length - 1, (int) range.upper);
            count = Math.max(0, last - first + 1);
        }
        firstPie = first;

        boolean relayout = pies.size() != count;
        while (pies.size() > count) {
            pies.remove(pies.size() - 1).dispose();
        }
        while (pies.size() < count) {
            pies.add(createPie());
        }

        String[] ids = new String[series.length];
        Color[] colors = new Color[series.length];
        for (int j = 0; j < series.length; j++) {
            ids[j] = String.valueOf(j);
            colors[j] = ((IBarSeries<?>) series[j]).getBarColor();
        }
        for (int i = 0; i < count; i++) {
            Chart pie = pies.get(i);
            double[] values = new double[series.length];
            double total = 0;
            for (int j = 0; j < series.length; j++) {
                double[] d = series[j].getXSeries();
                values[j] = d != null && d.length > first + i ? d[first + i] : 0;
                total += values[j];
            }
            // A circular series only ever adds nodes, so replace it to change the data.
            if (pie.getSeriesSet().getSeries(PIE_SERIES_ID) != null) {
                pie.getSeriesSet().deleteSeries(PIE_SERIES_ID);
            }
            // An empty pie gets no series; paintEmptyPie draws its outline instead.
            if (total > 0) {
                ICircularSeries<?> circular = (ICircularSeries<?>) pie.getSeriesSet()
                        .createSeries(ISeries.SeriesType.PIE, PIE_SERIES_ID);
                circular.setSeries(ids, values);
                for (int j = 0; j < ids.length; j++) {
                    circular.setColor(ids[j], colors[j]);
                }
            }
            pie.getTitle().setText(names[first + i]);
            pie.redraw();
        }

        if (relayout) {
            pieArea.setLayout(newPieLayout(count));
            pieArea.layout(true);
        }
        redraw();
    }

    private Chart createPie() {
        Chart pie = new Chart(pieArea, SWT.NONE);
        pie.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        pie.setBackground(pieArea.getBackground());
        pie.getPlotArea().setBackground(pieArea.getBackground());
        pie.getLegend().setVisible(false);
        for (IAxis axis : pie.getAxisSet().getAxes()) {
            axis.getTitle().setVisible(false);
            axis.getTick().setVisible(false);
            axis.getGrid().setStyle(LineStyle.NONE);
        }
        ITitle title = pie.getTitle();
        title.setForeground(getDisplay().getSystemColor(SWT.COLOR_BLACK));
        pie.getPlotArea().getControl().addPaintListener(e -> paintEmptyPie(pie, e.gc));
        // Mouse listeners are registered on this chart, so pass on what happens over the pies.
        for (Control c : new Control[] { pie, pie.getPlotArea().getControl() }) {
            c.addListener(SWT.MouseMove, mouseForwarder);
            c.addListener(SWT.MouseEnter, mouseForwarder);
            c.addListener(SWT.MouseExit, mouseForwarder);
        }
        return pie;
    }

    private static GridLayout newPieLayout(int columns) {
        GridLayout layout = new GridLayout(Math.max(1, columns), true);
        layout.marginWidth = 0;
        layout.marginHeight = 0;
        layout.horizontalSpacing = 0;
        layout.verticalSpacing = 0;
        return layout;
    }

    /**
     * Draws the outline of a pie whose values are all zero, at the size SWTChart would give it.
     */
    private static void paintEmptyPie(Chart pie, GC gc) {
        if (pie.getSeriesSet().getSeries(PIE_SERIES_ID) != null) {
            return;
        }
        Point size = pie.getPlotArea().getControl().getSize();
        // SWTChart keeps a 5% margin around a single level pie.
        int diameter = (int) (Math.min(size.x, size.y) / 1.05);
        gc.setForeground(gc.getDevice().getSystemColor(SWT.COLOR_BLACK));
        gc.setLineWidth(1);
        gc.drawOval((size.x - diameter) / 2, (size.y - diameter) / 2, diameter, diameter);
    }

    private void forwardMouseEvent(Event e) {
        Event event = new Event();
        event.widget = this;
        event.time = e.time;
        event.stateMask = e.stateMask;
        Point p = getDisplay().map((Control) e.widget, this, e.x, e.y);
        event.x = p.x;
        event.y = p.y;
        notifyListeners(e.type, event);
    }

    private void paintPieChart(PaintEvent e) {
        // The x-axis range is changed by clients after the data, so follow it here.
        Range range = getAxisSet().getXAxis(0).getRange();
        if (!updateScheduled && (shownRange == null || range.lower != shownRange.lower
                || range.upper != shownRange.upper)) {
            updateScheduled = true;
            getDisplay().asyncExec(() -> {
                updateScheduled = false;
                updatePies();
            });
        }

        GC gc = e.gc;
        if (getSeriesSet().getSeries().length == 0) {
            Rectangle bounds = gc.getClipping();
            drawText(gc, "No data", 15, bounds.width / 2, bounds.height / 2, SWT.CENTER); //$NON-NLS-1$
            return;
        }
        if (getLegend().isVisible()) {
            Rectangle legendBounds = ((Control) getLegend()).getBounds();
            String text = getAxisSet().getXAxis(0).getTitle().getText();
            drawText(gc, text, 10, legendBounds.x + legendBounds.width / 2, legendBounds.y, SWT.BOTTOM);
        }
    }

    /**
     * Draws bold text centered horizontally on centerX. With vAlign SWT.CENTER the text is
     * centered vertically on y, with SWT.BOTTOM it ends at y.
     */
    private static void drawText(GC gc, String text, int size, int centerX, int y, int vAlign) {
        Font oldFont = gc.getFont();
        Font font = new Font(gc.getDevice(), FONT, size, SWT.BOLD);
        gc.setForeground(gc.getDevice().getSystemColor(SWT.COLOR_BLACK));
        gc.setFont(font);
        Point textSize = gc.textExtent(text);
        gc.drawText(text, centerX - textSize.x / 2, vAlign == SWT.BOTTOM ? y - textSize.y : y - textSize.y / 2, true);
        gc.setFont(oldFont);
        font.dispose();
    }
}
