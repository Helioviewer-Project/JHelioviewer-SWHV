package org.helioviewer.jhv.io.catalog;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.function.Consumer;

import javax.annotation.Nullable;

import org.helioviewer.jhv.io.ImageRequestSettings;
import org.helioviewer.jhv.io.TimeSelector;
import org.helioviewer.jhv.thread.UiTimer;

// Searches one archive shortly after its query changes and loads the selected results; UI-thread confined.
public abstract class CatalogModel<T> {

    public interface View {
        void changed();
        void selectionChanged();
        void hide();
        // A modal OK/Cancel question; ok runs on OK.
        void confirm(Question question, Runnable ok);
    }

    // JOptionPane.showConfirmDialog(title, text, OK_CANCEL_OPTION, WARNING_MESSAGE).
    public record Question(String title, String text) {}

    // A labeled query row: a combo box over items.
    public record Query(String label, List<String> items, int index, boolean enabled) {}

    private static final int SEARCH_DELAY = 500; // ms
    private static final View detached = new View() {
        @Override public void changed() {}
        @Override public void selectionChanged() {}
        @Override public void hide() {}
        @Override public void confirm(Question question, Runnable ok) {}
    };

    protected final TimeSelector times;
    private final UiTimer searchTimer;
    private final BitSet selected = new BitSet();
    private View view = detached;
    private int searchRequest;
    @Nullable
    private List<T> results; // null until a search answers
    private String status = " ";
    private boolean canAdd;
    private boolean listening; // the selector listener is added after its initial time

    @SuppressWarnings("this-escape")
    protected CatalogModel() {
        searchTimer = new UiTimer(SEARCH_DELAY, this::search);
        searchTimer.setRepeats(false);
        times = new TimeSelector((start, end) -> {
            if (listening)
                timeChanged();
        }, this::changed);
        ImageRequestSettings settings = ImageRequestSettings.instance();
        times.setTime(settings.start(), settings.end());
        listening = true;
    }

    public void attach(View _view) { view = _view; }
    public void detach(View _view) { if (view == _view) view = detached; }

    public TimeSelector times() { return times; }
    public String status() { return status; }
    public List<T> results() { return results == null ? List.of() : results; }
    public boolean isSelected(int index) { return selected.get(index); }
    public int selectedCount() { return selected.cardinality(); }

    public List<T> selectedItems() {
        if (results == null || selected.isEmpty())
            return List.of();
        List<T> items = new ArrayList<>(selected.cardinality());
        for (int i = selected.nextSetBit(0); i >= 0 && i < results.size(); i = selected.nextSetBit(i + 1))
            items.add(results.get(i));
        return items;
    }

    public void setSelectedIndices(int[] indices) {
        int size = results == null ? 0 : results.size();
        selected.clear();
        for (int index : indices) {
            if (index >= 0 && index < size)
                selected.set(index);
        }
        updateStatus();
        view.selectionChanged();
    }

    public abstract List<Query> queries();

    // A query row changed its selection.
    public abstract void choose(int row, int index);

    // Starts the search; false when the query is not complete.
    protected abstract boolean startSearch(Consumer<List<T>> onResult, Consumer<Throwable> onFailure);

    protected abstract void load(List<T> items);

    // Why the selection cannot be added, or null.
    @Nullable
    protected String refuse(List<T> selected) { return null; }

    // Appended to the selection count.
    protected String describe(List<T> selected) { return ""; }

    // A question before loading, or null.
    @Nullable
    protected Question confirm(List<T> selected) { return null; }

    protected String nothingFound() { return "Nothing found"; }

    public boolean timeEnabled() { return true; }

    protected void timeChanged() { scheduleSearch(); }

    public void show() {
        listening = true;
        scheduleSearch();
    }

    public String addText() {
        int count = selected.cardinality();
        return count == 0 ? "Add" : "Add " + count;
    }

    public boolean canAdd() {
        return canAdd;
    }

    // Searches once the query has settled.
    protected final void scheduleSearch() {
        if (!listening) return;
        searchRequest++;
        searchTimer.stop();
        results = null;
        selected.clear();
        canAdd = false;
        status = "Searching…";
        view.changed();
        view.selectionChanged();
        searchTimer.restart();
    }

    // Drops the results and any search in flight.
    protected final void clearResults() {
        searchRequest++;
        searchTimer.stop();
        setResults(null);
    }

    protected final void setStatus(String _status) {
        status = _status;
        view.changed();
    }

    protected final void changed() { if (listening) view.changed(); }

    private void search() {
        int request = searchRequest;
        if (!startSearch(found -> {
            if (request == searchRequest)
                setResults(found);
        }, t -> {
            if (request == searchRequest)
                setStatus("Search failed: " + t.getMessage());
        }))
            setStatus(" ");
    }

    private void setResults(@Nullable List<T> found) {
        results = found == null ? null : List.copyOf(found);
        selected.clear();
        if (results != null && !results.isEmpty())
            selected.set(0, results.size());
        updateStatus();
        view.changed();
        view.selectionChanged();
    }

    // Without results the status belongs to whoever set it last.
    private void updateStatus() {
        if (results == null) {
            canAdd = false;
            return;
        }
        List<T> items = selectedItems();
        String reason = items.isEmpty() ? null : refuse(items);
        canAdd = !items.isEmpty() && reason == null;
        int found = results.size();
        if (reason != null)
            status = reason;
        else if (found == 0)
            status = nothingFound();
        else
            status = found + " found, " + (items.size() == found ? "all" : items.size()) + " selected" + describe(items);
    }

    public void add() {
        if (!canAdd)
            return;
        List<T> items = selectedItems();
        // PunchDialog.load: the question blocks the dialog and a declined load leaves it open.
        Question question = confirm(items);
        if (question == null) {
            load(items);
            view.hide();
        } else
            view.confirm(question, () -> {
                load(items);
                view.hide();
            });
    }

    public void cancel() { view.hide(); }

    // A late orbit or SOOP list may update the selector, but must not start another search.
    public void dismissed() {
        listening = false;
        clearResults();
    }

}
