/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/GUIForms/JFrame.java to edit this template
 */
package com.dl.videobrowser;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.formdev.flatlaf.FlatDarculaLaf;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.extras.FlatSVGUtils;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import com.formdev.flatlaf.themes.FlatMacLightLaf;
import com.formdev.flatlaf.util.SystemFileChooser;
import com.formdev.flatlaf.util.SystemInfo;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.awt.Image;
import java.awt.Taskbar;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
import javax.swing.JFrame;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.ListModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;

/**
 * High-performance Video Browser and Metadata Inspector.
 *
 * @author DoctorLestrange
 */
public class VideoBrowser extends javax.swing.JFrame {

    private final List<VideoInfo> extractedVideoData = Collections.synchronizedList(new ArrayList<>());
    private String validFolderPath = "";
    private volatile boolean isExtracting = false;
    private volatile boolean isFFprobeAvailable = false;
    private static volatile String resolvedFFprobePath = "ffprobe";
    private boolean isInitializingTheme = false;

    private static final ObjectMapper JSON_MAPPER = createObjectMapper();

    private static ObjectMapper createObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        mapper.configure(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY, true);
        return mapper;
    }

    /**
     * TableModel that retains the backing VideoInfo list so row actions map
     * directly to the exact item without filename ambiguity.
     */
    static class VideoTableModel extends DefaultTableModel {

        private final List<VideoInfo> rows;

        VideoTableModel(Object[][] data, Object[] columnNames, List<VideoInfo> rows) {
            super(data, columnNames);
            this.rows = rows != null ? rows : Collections.emptyList();
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }

        VideoInfo getVideoAt(int modelRow) {
            if (modelRow >= 0 && modelRow < rows.size()) {
                return rows.get(modelRow);
            }
            return null;
        }
    }

    /**
     * Creates new form VideoBrowser
     */
    public VideoBrowser() {
        initComponents();
        initAppIcon();
        this.setMinimumSize(new Dimension(800, 500));
        logList.setModel(new DefaultListModel<>());
        setupTableContextMenu();
        setupLogContextMenu();
        setupCustomShortcuts();
        setupSearchListener();
        isInitializingTheme = true;
        populateThemeCB();
        initTheme();
        isInitializingTheme = false;
        checkFFprobeAvailabilityAsync();
    }

    private void initAppIcon() {
        List<Image> icons = loadWindowIconImages();
        if (!icons.isEmpty()) {
            setIconImages(icons);
        }
        try {
            if (Taskbar.isTaskbarSupported()) {
                Taskbar taskbar = Taskbar.getTaskbar();
                if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) {
                    Image taskbarIcon = loadTaskbarIconImage();
                    if (taskbarIcon != null) {
                        taskbar.setIconImage(taskbarIcon);
                    }
                }
            }
        } catch (UnsupportedOperationException | SecurityException ignored) {
        }
    }

    static List<Image> loadWindowIconImages() {
        try {
            URL svgUrl = VideoBrowser.class.getResource("/icons/video-browser.svg");
            if (svgUrl != null) {
                List<Image> images = FlatSVGUtils.createWindowIconImages(svgUrl);
                if (images != null && !images.isEmpty()) {
                    return images;
                }
            }
        } catch (Exception ignored) {
        }
        try {
            URL pngUrl = VideoBrowser.class.getResource("/icons/video-browser.png");
            if (pngUrl != null) {
                return List.of(new ImageIcon(pngUrl).getImage());
            }
        } catch (Exception ignored) {
        }
        return Collections.emptyList();
    }

    static Image loadTaskbarIconImage() {
        try {
            URL svgUrl = VideoBrowser.class.getResource("/icons/video-browser.svg");
            if (svgUrl != null) {
                return FlatSVGUtils.svg2image(svgUrl, 256, 256);
            }
        } catch (Exception ignored) {
        }
        try {
            URL pngUrl = VideoBrowser.class.getResource("/icons/video-browser.png");
            if (pngUrl != null) {
                return new ImageIcon(pngUrl).getImage();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * Video Metadata Data Model
     */
    public static class VideoInfo {

        public String fileName = "";
        public String filePath = "";
        public double durationSeconds = 0.0;
        public String videoCodec = "Unknown";
        public String resolution = "N/A"; // e.g., "1920x1080"
        public long bitRate = 0; // in bits per second
        public long fileSize = 0; // in bytes

        public VideoInfo() {
        }

        @Override
        public String toString() {
            return String.format("%s | %s | %.2fs | %s | %d bps", fileName, resolution, durationSeconds, videoCodec, bitRate);
        }
    }

    /**
     * This method is called from within the constructor to initialize the form. WARNING: Do NOT modify this code. The content of this method is
     * always regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        sortBG = new javax.swing.ButtonGroup();
        selectDirectoryLabel = new javax.swing.JLabel();
        pathTF = new javax.swing.JTextField();
        browseButton = new javax.swing.JButton();
        loadButton = new javax.swing.JButton();
        tableSP = new javax.swing.JScrollPane();
        mainTable = new javax.swing.JTable();
        sortLabel = new javax.swing.JLabel();
        sortCB = new javax.swing.JComboBox<>();
        resCB = new javax.swing.JCheckBox();
        durationCB = new javax.swing.JCheckBox();
        sizeCB = new javax.swing.JCheckBox();
        codecCB = new javax.swing.JCheckBox();
        bitrateCB = new javax.swing.JCheckBox();
        progressBar = new javax.swing.JProgressBar();
        themeCB = new javax.swing.JComboBox<>();
        themeLabel = new javax.swing.JLabel();
        themeSeparator = new javax.swing.JSeparator();
        ascRB = new javax.swing.JRadioButton();
        desRB = new javax.swing.JRadioButton();
        logListScrollPane = new javax.swing.JScrollPane();
        logList = new javax.swing.JList<>();
        searchPanel = new javax.swing.JPanel();
        searchTF = new javax.swing.JTextField();
        searchLabel = new javax.swing.JLabel();
        clearSearchButton = new javax.swing.JButton();
        clearTableButton = new javax.swing.JButton();
        resetFiltersButton = new javax.swing.JButton();
        menuBar = new javax.swing.JMenuBar();
        fileMenu = new javax.swing.JMenu();
        exportMI = new javax.swing.JMenuItem();
        loadMI = new javax.swing.JMenuItem();
        exitMI = new javax.swing.JMenuItem();
        editMenu = new javax.swing.JMenu();
        showLogsCBMI = new javax.swing.JCheckBoxMenuItem();
        showSearchCBMI = new javax.swing.JCheckBoxMenuItem();

        setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
        setTitle("Video Browser");

        selectDirectoryLabel.setLabelFor(pathTF);
        selectDirectoryLabel.setText("Select Directory");
        selectDirectoryLabel.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                selectDirectoryLabelMouseClicked(evt);
            }
        });

        pathTF.addActionListener(this::pathTFActionPerformed);

        browseButton.setText("Browse");
        browseButton.addActionListener(this::browseButtonActionPerformed);

        loadButton.setText("Extract Video Data");
        loadButton.addActionListener(this::loadButtonActionPerformed);

        tableSP.setViewportView(mainTable);

        sortLabel.setLabelFor(sortCB);
        sortLabel.setText("Sort By");

        sortCB.setModel(new javax.swing.DefaultComboBoxModel<>(new String[] { "Name", "Duration", "Size", "Codec", "Resolution", "Bitrate" }));
        sortCB.addActionListener(this::tableViewActionPerformed);

        resCB.setText("Resolution");
        resCB.addActionListener(this::tableViewActionPerformed);

        durationCB.setSelected(true);
        durationCB.setText("Duration");
        durationCB.addActionListener(this::tableViewActionPerformed);

        sizeCB.setText("Size");
        sizeCB.addActionListener(this::tableViewActionPerformed);

        codecCB.setText("Codec");
        codecCB.addActionListener(this::tableViewActionPerformed);

        bitrateCB.setText("Bitrate");
        bitrateCB.addActionListener(this::tableViewActionPerformed);

        themeCB.addActionListener(this::themeCBActionPerformed);

        themeLabel.setLabelFor(themeCB);
        themeLabel.setText("App Theme");

        themeSeparator.setOrientation(javax.swing.SwingConstants.VERTICAL);

        sortBG.add(ascRB);
        ascRB.setSelected(true);
        ascRB.setText("Ascending");
        ascRB.addActionListener(this::tableViewActionPerformed);

        sortBG.add(desRB);
        desRB.setText("Descending");
        desRB.addActionListener(this::tableViewActionPerformed);

        logListScrollPane.setBorder(javax.swing.BorderFactory.createTitledBorder(null, "Logs", javax.swing.border.TitledBorder.CENTER, javax.swing.border.TitledBorder.DEFAULT_POSITION));
        logListScrollPane.setMinimumSize(new java.awt.Dimension(22, 80));

        logList.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, 0, 13)); // NOI18N
        logList.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        logList.setVisibleRowCount(1);
        logListScrollPane.setViewportView(logList);

        searchLabel.setLabelFor(searchTF);
        searchLabel.setText("Search");
        searchLabel.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                searchLabelMouseClicked(evt);
            }
        });

        clearSearchButton.setText("Clear Search");
        clearSearchButton.addActionListener(this::clearSearchButtonActionPerformed);

        clearTableButton.setText("Clear Table");
        clearTableButton.addActionListener(this::clearTableButtonActionPerformed);

        resetFiltersButton.setText("Reset Filters");
        resetFiltersButton.addActionListener(this::resetFiltersButtonActionPerformed);

        javax.swing.GroupLayout searchPanelLayout = new javax.swing.GroupLayout(searchPanel);
        searchPanel.setLayout(searchPanelLayout);
        searchPanelLayout.setHorizontalGroup(
            searchPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(searchPanelLayout.createSequentialGroup()
                .addGap(0, 0, 0)
                .addComponent(searchLabel)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addComponent(searchTF)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addComponent(clearSearchButton)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(resetFiltersButton)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(clearTableButton)
                .addGap(0, 0, 0))
        );
        searchPanelLayout.setVerticalGroup(
            searchPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, searchPanelLayout.createSequentialGroup()
                .addGap(0, 0, 0)
                .addGroup(searchPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(searchLabel)
                    .addComponent(searchTF, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addComponent(clearSearchButton)
                    .addComponent(clearTableButton)
                    .addComponent(resetFiltersButton))
                .addGap(0, 0, 0))
        );

        fileMenu.setText("File");

        exportMI.setAccelerator(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_E, java.awt.event.InputEvent.CTRL_DOWN_MASK));
        exportMI.setText("Export JSON");
        exportMI.addActionListener(this::exportMIActionPerformed);
        fileMenu.add(exportMI);

        loadMI.setAccelerator(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_O, java.awt.event.InputEvent.CTRL_DOWN_MASK));
        loadMI.setText("Load JSON");
        loadMI.addActionListener(this::loadMIActionPerformed);
        fileMenu.add(loadMI);

        exitMI.setAccelerator(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_Q, java.awt.event.InputEvent.CTRL_DOWN_MASK));
        exitMI.setText("Exit Program");
        exitMI.addActionListener(this::exitMIActionPerformed);
        fileMenu.add(exitMI);

        menuBar.add(fileMenu);

        editMenu.setText("Edit");

        showLogsCBMI.setAccelerator(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_L, java.awt.event.InputEvent.CTRL_DOWN_MASK));
        showLogsCBMI.setSelected(true);
        showLogsCBMI.setText("Show Logs");
        showLogsCBMI.addActionListener(this::showLogsCBMIActionPerformed);
        editMenu.add(showLogsCBMI);

        showSearchCBMI.setAccelerator(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F, java.awt.event.InputEvent.CTRL_DOWN_MASK));
        showSearchCBMI.setSelected(true);
        showSearchCBMI.setText("Show Search");
        showSearchCBMI.addActionListener(this::showSearchCBMIActionPerformed);
        editMenu.add(showSearchCBMI);

        menuBar.add(editMenu);

        setJMenuBar(menuBar);

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(getContentPane());
        getContentPane().setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(progressBar, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addGroup(layout.createSequentialGroup()
                        .addComponent(durationCB)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                        .addComponent(sizeCB)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                        .addComponent(codecCB)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                        .addComponent(resCB)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                        .addComponent(bitrateCB)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED, 64, Short.MAX_VALUE)
                        .addComponent(sortLabel)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                        .addComponent(sortCB, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                        .addComponent(ascRB)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(desRB))
                    .addGroup(layout.createSequentialGroup()
                        .addComponent(selectDirectoryLabel)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                        .addComponent(pathTF)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                        .addComponent(browseButton)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                        .addComponent(themeSeparator, javax.swing.GroupLayout.PREFERRED_SIZE, 3, javax.swing.GroupLayout.PREFERRED_SIZE)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                        .addComponent(themeLabel)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                        .addComponent(themeCB, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE))
                    .addComponent(loadButton, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addComponent(logListScrollPane, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addComponent(tableSP)
                    .addComponent(searchPanel, javax.swing.GroupLayout.Alignment.TRAILING, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
                .addContainerGap())
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.CENTER)
                    .addComponent(themeSeparator, javax.swing.GroupLayout.PREFERRED_SIZE, 14, javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addComponent(themeLabel)
                    .addComponent(themeCB, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addComponent(browseButton)
                    .addComponent(pathTF, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addComponent(selectDirectoryLabel))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addComponent(loadButton)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addComponent(progressBar, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.CENTER)
                    .addComponent(sortLabel)
                    .addComponent(desRB)
                    .addComponent(sortCB, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addComponent(ascRB)
                    .addComponent(resCB)
                    .addComponent(durationCB)
                    .addComponent(sizeCB)
                    .addComponent(codecCB)
                    .addComponent(bitrateCB))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addComponent(searchPanel, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                .addComponent(tableSP, javax.swing.GroupLayout.DEFAULT_SIZE, 271, Short.MAX_VALUE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(logListScrollPane, javax.swing.GroupLayout.PREFERRED_SIZE, 105, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addContainerGap())
        );

        layout.linkSize(javax.swing.SwingConstants.VERTICAL, new java.awt.Component[] {ascRB, bitrateCB, codecCB, desRB, durationCB, resCB, sizeCB, sortCB, sortLabel});

        layout.linkSize(javax.swing.SwingConstants.VERTICAL, new java.awt.Component[] {browseButton, themeSeparator});

        pack();
    }// </editor-fold>//GEN-END:initComponents

    private void pathTFActionPerformed(java.awt.event.ActionEvent evt) {
        extractVideoDetails(pathTF.getText());
    }

    private void browseButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_browseButtonActionPerformed
        try {
            SystemFileChooser folderChooser = new SystemFileChooser();
            folderChooser.setStateStoreID("browseDirectory");
            folderChooser.setDialogTitle("Select Video Directory");
            folderChooser.setFileSelectionMode(SystemFileChooser.DIRECTORIES_ONLY);
            String current = pathTF.getText().trim();
            if (!current.isEmpty()) {
                File currentDir = new File(current);
                if (currentDir.exists() && currentDir.isDirectory()) {
                    folderChooser.setCurrentDirectory(currentDir);
                }
            }
            int result = folderChooser.showOpenDialog(this);
            if (result == SystemFileChooser.APPROVE_OPTION) {
                File file = folderChooser.getSelectedFile();
                if (file != null) {
                    pathTF.setText(file.getAbsolutePath());
                }
            }
        } catch (HeadlessException | IllegalStateException e) {
            showErrorMessage(e);
        }
    }//GEN-LAST:event_browseButtonActionPerformed

    private void themeCBActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_themeCBActionPerformed
        if (isInitializingTheme) {
            return;
        }
        String selected = (String) themeCB.getSelectedItem();
        if (selected == null) {
            return;
        }
        try {
            switch (selected) {
                case "Light" ->
                    UIManager.setLookAndFeel(new FlatLightLaf());
                case "Dark" ->
                    UIManager.setLookAndFeel(new FlatDarkLaf());
                case "IntelliJ" ->
                    UIManager.setLookAndFeel(new FlatIntelliJLaf());
                case "Darcula" ->
                    UIManager.setLookAndFeel(new FlatDarculaLaf());
                case "Cupertino Light" ->
                    UIManager.setLookAndFeel(new FlatMacLightLaf());
                case "Cupertino Dark" ->
                    UIManager.setLookAndFeel(new FlatMacDarkLaf());
            }
            FlatLaf.updateUI();
            SwingUtilities.updateComponentTreeUI(this);
        } catch (UnsupportedLookAndFeelException e) {
            showErrorMessage(e);
        }
    }//GEN-LAST:event_themeCBActionPerformed

    private void loadButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_loadButtonActionPerformed
        extractVideoDetails(pathTF.getText());
    }//GEN-LAST:event_loadButtonActionPerformed

    private void tableViewActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_tableViewActionPerformed
        populateTable();
    }//GEN-LAST:event_tableViewActionPerformed

    private void showLogsCBMIActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_showLogsCBMIActionPerformed
        logListScrollPane.setVisible(showLogsCBMI.isSelected());
        if (logListScrollPane.getParent() != null) {
            logListScrollPane.getParent().revalidate();
            logListScrollPane.getParent().repaint();
        }
    }//GEN-LAST:event_showLogsCBMIActionPerformed

    private void exitMIActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_exitMIActionPerformed
        closeWithConfirmation(this);
    }//GEN-LAST:event_exitMIActionPerformed

    private void exportMIActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_exportMIActionPerformed
        if (extractedVideoData.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No video data available to export!", "Warning", JOptionPane.WARNING_MESSAGE);
            return;
        }

        SystemFileChooser fileChooser = new SystemFileChooser();
        fileChooser.setStateStoreID("exportJson");
        fileChooser.setDialogTitle("Save Exported Data as JSON");
        fileChooser.setFileFilter(new SystemFileChooser.FileNameExtensionFilter("JSON Files (*.json)", "json"));
        fileChooser.setAcceptAllFileFilterUsed(false);
        fileChooser.putPlatformProperty(SystemFileChooser.WINDOWS_DEFAULT_EXTENSION, "json");

        File initialDir = fileChooser.getCurrentDirectory();
        if (initialDir != null) {
            fileChooser.setSelectedFile(new File(initialDir, "video_metadata_export.json"));
        } else {
            fileChooser.setSelectedFile(new File("video_metadata_export.json"));
        }

        int userSelection = fileChooser.showSaveDialog(this);

        if (userSelection == SystemFileChooser.APPROVE_OPTION) {
            File fileToSave = fileChooser.getSelectedFile();
            if (fileToSave == null) {
                return;
            }

            String filePath = fileToSave.getAbsolutePath();
            boolean appendedExtension = false;
            if (!filePath.toLowerCase(Locale.ROOT).endsWith(".json")) {
                fileToSave = new File(filePath + ".json");
                appendedExtension = true;
            }

            if (appendedExtension && fileToSave.exists()) {
                int confirm = JOptionPane.showConfirmDialog(
                        this,
                        "The file '" + fileToSave.getName() + "' already exists.\nDo you want to overwrite it?",
                        "Confirm Overwrite",
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE
                );
                if (confirm != JOptionPane.YES_OPTION) {
                    return;
                }
            }

            exportDataToJson(fileToSave);
        }
    }//GEN-LAST:event_exportMIActionPerformed

    private void showSearchCBMIActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_showSearchCBMIActionPerformed
        searchPanel.setVisible(showSearchCBMI.isSelected());
        if (searchPanel.getParent() != null) {
            searchPanel.getParent().revalidate();
            searchPanel.getParent().repaint();
        }
    }//GEN-LAST:event_showSearchCBMIActionPerformed

    private void clearSearchButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_clearSearchButtonActionPerformed
        searchTF.setText("");
    }//GEN-LAST:event_clearSearchButtonActionPerformed

    private void loadMIActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_loadMIActionPerformed
        if (isExtracting) {
            log("Cannot load JSON while extraction is in progress.");
            return;
        }
        try {
            SystemFileChooser fileChooser = new SystemFileChooser();
            fileChooser.setStateStoreID("loadJson");
            fileChooser.setDialogTitle("Load Video Metadata JSON");
            fileChooser.setFileFilter(new SystemFileChooser.FileNameExtensionFilter("JSON Files (*.json)", "json"));
            int result = fileChooser.showOpenDialog(this);
            if (result == SystemFileChooser.APPROVE_OPTION) {
                File jsonFile = fileChooser.getSelectedFile();
                if (jsonFile == null) {
                    return;
                }
                List<VideoInfo> data = JSON_MAPPER.readValue(jsonFile, new TypeReference<List<VideoInfo>>() {
                });
                if (data != null) {
                    data.removeIf(Objects::isNull);
                }
                if (data == null || data.isEmpty()) {
                    JOptionPane.showMessageDialog(this, "The selected JSON file contains no video records.", "Empty Dataset", JOptionPane.WARNING_MESSAGE);
                    return;
                }

                synchronized (extractedVideoData) {
                    extractedVideoData.clear();
                    extractedVideoData.addAll(data);
                }

                validFolderPath = "";
                for (VideoInfo info : data) {
                    if (info.filePath != null && !info.filePath.isEmpty()) {
                        File parentFile = new File(info.filePath).getParentFile();
                        if (parentFile != null && parentFile.exists()) {
                            validFolderPath = parentFile.getAbsolutePath();
                            pathTF.setText(validFolderPath);
                            break;
                        }
                    }
                }

                populateTable();
                log("Data from JSON loaded successfully (" + data.size() + " items).");
            }
        } catch (HeadlessException | IllegalStateException | IOException e) {
            showErrorMessage(e);
        }
    }//GEN-LAST:event_loadMIActionPerformed

    private void resetFiltersButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_resetFiltersButtonActionPerformed
        resetFilters();
    }//GEN-LAST:event_resetFiltersButtonActionPerformed

    private void clearTableButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_clearTableButtonActionPerformed
        if (isExtracting) {
            log("Cannot clear table while extraction is in progress.");
            return;
        }
        synchronized (extractedVideoData) {
            extractedVideoData.clear();
        }
        validFolderPath = "";
        pathTF.setText("");
        progressBar.setValue(0);
        progressBar.setStringPainted(false);
        resetFilters();
        mainTable.setRowSorter(null);
        mainTable.setModel(new DefaultTableModel());
        log("Table & data cleared.");
    }//GEN-LAST:event_clearTableButtonActionPerformed

    private void selectDirectoryLabelMouseClicked(java.awt.event.MouseEvent evt) {//GEN-FIRST:event_selectDirectoryLabelMouseClicked
        pathTF.requestFocusInWindow();
    }//GEN-LAST:event_selectDirectoryLabelMouseClicked

    private void searchLabelMouseClicked(java.awt.event.MouseEvent evt) {//GEN-FIRST:event_searchLabelMouseClicked
        searchTF.requestFocusInWindow();
    }//GEN-LAST:event_searchLabelMouseClicked

    private void resetFilters() {
        durationCB.setSelected(true);
        sizeCB.setSelected(false);
        codecCB.setSelected(false);
        resCB.setSelected(false);
        bitrateCB.setSelected(false);
        sortCB.setSelectedIndex(0);
        ascRB.setSelected(true);
        searchTF.setText("");
        if (!extractedVideoData.isEmpty()) {
            populateTable();
        }
    }

    private void exportDataToJson(File file) {
        final List<VideoInfo> snapshot;
        synchronized (extractedVideoData) {
            snapshot = new ArrayList<>(extractedVideoData);
        }

        new Thread(() -> {
            try {
                JSON_MAPPER.writerWithDefaultPrettyPrinter().writeValue(file, snapshot);

                SwingUtilities.invokeLater(() -> {
                    log("Data successfully exported to: " + file.getAbsolutePath());
                    JOptionPane.showMessageDialog(this, "Export Successful!\n" + file.getAbsolutePath(), "Success", JOptionPane.INFORMATION_MESSAGE);
                });

            } catch (IOException e) {
                SwingUtilities.invokeLater(() -> {
                    log("Export failed: " + e.getMessage());
                    showErrorMessage(e);
                });
            }
        }, "ExportJsonWorker").start();
    }

    private void populateTable() {
        if (extractedVideoData.isEmpty()) {
            mainTable.setRowSorter(null);
            mainTable.setModel(new DefaultTableModel());
            return;
        }
        boolean duration = durationCB.isSelected();
        boolean size = sizeCB.isSelected();
        boolean codec = codecCB.isSelected();
        boolean resolution = resCB.isSelected();
        boolean bitrate = bitrateCB.isSelected();
        boolean descending = desRB.isSelected();
        String sortBy = sortCB.getSelectedItem() != null ? sortCB.getSelectedItem().toString() : "Name";

        TableModel tableModel = createVideoTableModel(sortBy, descending, duration, size, codec, resolution, bitrate);
        mainTable.setModel(tableModel);

        TableRowSorter<TableModel> sorter = new TableRowSorter<>(tableModel);
        for (int i = 0; i < tableModel.getColumnCount(); i++) {
            String colName = tableModel.getColumnName(i);
            switch (colName) {
                case "File Name", "Codec" ->
                    sorter.setComparator(i, String.CASE_INSENSITIVE_ORDER);
                case "Duration" ->
                    sorter.setComparator(i, (o1, o2) -> Long.compare(parseDurationToSeconds(o1), parseDurationToSeconds(o2)));
                case "Size" ->
                    sorter.setComparator(i, (o1, o2) -> Long.compare(parseSizeStringToKb(o1), parseSizeStringToKb(o2)));
                case "Bitrate" ->
                    sorter.setComparator(i, (o1, o2) -> Long.compare(parseBitrateStringToKbps(o1), parseBitrateStringToKbps(o2)));
                case "Resolution" ->
                    sorter.setComparator(i, (o1, o2) -> Long.compare(calculatePixels(o1 != null ? o1.toString() : ""), calculatePixels(o2 != null ? o2.toString() : "")));
            }
        }
        mainTable.setRowSorter(sorter);

        filter();
        resizeColumnWidth();
    }

    private void filter() {
        if (!(mainTable.getRowSorter() instanceof TableRowSorter<?>)) {
            return;
        }
        @SuppressWarnings("unchecked")
        TableRowSorter<TableModel> sorter = (TableRowSorter<TableModel>) mainTable.getRowSorter();

        String text = searchTF.getText().trim();
        if (text.isEmpty()) {
            sorter.setRowFilter(null);
        } else {
            final String lower = text.toLowerCase();
            sorter.setRowFilter(new RowFilter<TableModel, Integer>() {
                @Override
                public boolean include(Entry<? extends TableModel, ? extends Integer> entry) {
                    int count = entry.getValueCount();
                    for (int i = 0; i < count; i++) {
                        Object val = entry.getValue(i);
                        if (val != null && val.toString().toLowerCase().contains(lower)) {
                            return true;
                        }
                    }
                    return false;
                }
            });
        }
    }

    private void setupSearchListener() {
        searchTF.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                filter();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                filter();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                filter();
            }
        });
    }

    private void resizeColumnWidth() {
        final TableColumnModel columnModel = mainTable.getColumnModel();
        int rowCount = Math.min(mainTable.getRowCount(), 150);
        for (int column = 0; column < mainTable.getColumnCount(); column++) {
            int width = 70;
            for (int row = 0; row < rowCount; row++) {
                javax.swing.table.TableCellRenderer renderer = mainTable.getCellRenderer(row, column);
                java.awt.Component comp = mainTable.prepareRenderer(renderer, row, column);
                width = Math.max(comp.getPreferredSize().width + 16, width);
            }
            javax.swing.table.JTableHeader header = mainTable.getTableHeader();
            if (header != null) {
                javax.swing.table.TableCellRenderer headerRenderer = header.getDefaultRenderer();
                java.awt.Component headerComp = headerRenderer.getTableCellRendererComponent(mainTable,
                        columnModel.getColumn(column).getHeaderValue(), false, false, 0, column);
                width = Math.max(width, headerComp.getPreferredSize().width + 24);
            }

            columnModel.getColumn(column).setPreferredWidth(width);
        }
    }

    private TableModel createVideoTableModel(String sortBy, boolean descending, boolean showDuration, boolean showSize, boolean showCodec,
            boolean showResolution, boolean showBitrate) {

        List<VideoInfo> sortedList;
        synchronized (extractedVideoData) {
            sortedList = new ArrayList<>(extractedVideoData);
        }

        Comparator<VideoInfo> comparator = switch (sortBy.toLowerCase()) {
            case "name" ->
                Comparator.comparing(o -> o.fileName != null ? o.fileName.toLowerCase() : "");
            case "duration" ->
                Comparator.comparingDouble(o -> o.durationSeconds);
            case "size" ->
                Comparator.comparingLong(o -> o.fileSize);
            case "codec" ->
                Comparator.comparing(o -> o.videoCodec != null ? o.videoCodec.toLowerCase() : "");
            case "bitrate" ->
                Comparator.comparingLong(o -> o.bitRate);
            case "resolution" ->
                (o1, o2) -> Long.compare(calculatePixels(o1.resolution), calculatePixels(o2.resolution));
            default ->
                Comparator.comparing(o -> o.fileName != null ? o.fileName.toLowerCase() : "");
        };

        if (descending) {
            comparator = comparator.reversed();
        }
        sortedList.sort(comparator);

        List<String> columnNames = new ArrayList<>();
        columnNames.add("File Name");
        if (showDuration) {
            columnNames.add("Duration");
        }
        if (showSize) {
            columnNames.add("Size");
        }
        if (showCodec) {
            columnNames.add("Codec");
        }
        if (showResolution) {
            columnNames.add("Resolution");
        }
        if (showBitrate) {
            columnNames.add("Bitrate");
        }

        Object[][] data = new Object[sortedList.size()][columnNames.size()];

        for (int i = 0; i < sortedList.size(); i++) {
            VideoInfo info = sortedList.get(i);
            int colIndex = 0;

            data[i][colIndex++] = info.fileName != null ? info.fileName : "";

            if (showDuration) {
                data[i][colIndex++] = formatDuration(info.durationSeconds);
            }
            if (showSize) {
                long sizeInKB = Math.max(0L, info.fileSize) / 1024L;
                data[i][colIndex++] = String.format(Locale.US, "%,d KB", sizeInKB);
            }
            if (showCodec) {
                data[i][colIndex++] = info.videoCodec != null ? info.videoCodec : "Unknown";
            }
            if (showResolution) {
                data[i][colIndex++] = info.resolution != null ? info.resolution : "N/A";
            }
            if (showBitrate) {
                long kbps = Math.max(0L, info.bitRate) / 1000L;
                data[i][colIndex++] = String.format(Locale.US, "%,d kbps", kbps);
            }
        }

        String[] columnsArray = columnNames.toArray(String[]::new);

        return new VideoTableModel(data, columnsArray, sortedList);
    }

    static long parseDurationToSeconds(Object obj) {
        if (obj == null) {
            return 0;
        }
        String s = obj.toString().trim();
        String[] parts = s.split(":");
        if (parts.length == 3) {
            try {
                long h = Long.parseLong(parts[0]);
                long m = Long.parseLong(parts[1]);
                long sec = Long.parseLong(parts[2]);
                if (h >= 0 && m >= 0 && sec >= 0) {
                    return h * 3600 + m * 60 + sec;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    static long parseSizeStringToKb(Object obj) {
        if (obj == null) {
            return 0;
        }
        String s = obj.toString().replaceAll("[^0-9]", "");
        if (s.isEmpty()) {
            return 0;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    static long parseBitrateStringToKbps(Object obj) {
        if (obj == null) {
            return 0;
        }
        String s = obj.toString().replaceAll("[^0-9]", "");
        if (s.isEmpty()) {
            return 0;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    static long calculatePixels(String res) {
        if (res == null) {
            return 0;
        }
        String lower = res.trim().toLowerCase(Locale.ROOT);
        if (!lower.contains("x")) {
            return 0;
        }
        try {
            String[] parts = lower.split("x");
            if (parts.length == 2) {
                long w = Long.parseLong(parts[0].trim());
                long h = Long.parseLong(parts[1].trim());
                if (w > 0 && h > 0) {
                    return w * h;
                }
            }
        } catch (NumberFormatException ignored) {
        }
        return 0;
    }

    static String formatDuration(double totalSeconds) {
        if (Double.isNaN(totalSeconds) || Double.isInfinite(totalSeconds) || totalSeconds < 0) {
            totalSeconds = 0.0;
        }
        long sec = Math.round(totalSeconds);
        long hours = sec / 3600;
        long remainder = sec % 3600;
        long minutes = remainder / 60;
        long seconds = remainder % 60;
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    /**
     * Extracts metadata for all video files in the specified directory.
     * Fully asynchronous with parallel worker threads; never freezes the UI.
     *
     * @param directoryPath The path to the folder containing videos.
     */
    private void extractVideoDetails(String directoryPath) {
        if (isExtracting) {
            log("Extraction is already in progress. Please wait...");
            return;
        }

        if (directoryPath == null || directoryPath.trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please select or enter a directory path.", "No Directory Specified", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String trimmed = directoryPath.trim();
        if ((trimmed.startsWith("\"") && trimmed.endsWith("\"")) || (trimmed.startsWith("'") && trimmed.endsWith("'"))) {
            trimmed = trimmed.substring(1, trimmed.length() - 1).trim();
        }
        final String cleanPath = trimmed;

        if (!isFFprobeAvailable && !detectFFprobe()) {
            promptFFprobeDownload();
            return;
        }

        // Set UI to loading state immediately on EDT (ZERO UI freeze)
        isExtracting = true;
        loadButton.setEnabled(false);
        pathTF.setEnabled(false);
        browseButton.setEnabled(false);
        loadMI.setEnabled(false);
        clearTableButton.setEnabled(false);
        progressBar.setVisible(true);
        progressBar.setIndeterminate(true);
        progressBar.setStringPainted(true);
        progressBar.setString("Scanning files on disk...");
        log("Scanning directory: " + cleanPath);

        // Dispatch directory scanning and extraction entirely to background worker
        new Thread(() -> {
            try {
                File folder = new File(cleanPath);
                if (!folder.exists() || !folder.isDirectory()) {
                    SwingUtilities.invokeLater(() -> {
                        JOptionPane.showMessageDialog(this, "The specified directory does not exist or is not a folder:\n" + cleanPath, "Invalid Directory", JOptionPane.ERROR_MESSAGE);
                        log("Error: Invalid directory path: " + cleanPath);
                    });
                    return;
                }

                // Ultra-fast in-memory extension pre-filter: avoids hitting disk attributes for non-video files!
                final String[] videoExtensions = new String[]{"mp4", "mkv", "avi", "mov", "flv", "wmv", "webm", "m4v", "ts", "m2ts", "vob", "ogv", "3gp", "mpg", "mpeg"};
                final java.util.Set<String> validExts = new java.util.HashSet<>(Arrays.asList(videoExtensions));

                File[] videoFiles = folder.listFiles((File dir, String name) -> {
                    int lastDot = name.lastIndexOf('.');
                    if (lastDot <= 0) {
                        return false;
                    }
                    String ext = name.substring(lastDot + 1).toLowerCase();
                    if (!validExts.contains(ext)) {
                        return false;
                    }
                    File f = new File(dir, name);
                    return f.isFile() && !f.isHidden();
                });

                if (videoFiles == null) {
                    SwingUtilities.invokeLater(() -> {
                        JOptionPane.showMessageDialog(this, "Could not read the specified directory. Please check folder permissions:\n" + folder.getAbsolutePath(), "Directory Access Error", JOptionPane.ERROR_MESSAGE);
                        log("Error: Could not list files in: " + folder.getAbsolutePath());
                    });
                    return;
                }

                if (videoFiles.length == 0) {
                    SwingUtilities.invokeLater(() -> {
                        JOptionPane.showMessageDialog(this, "No video files found in the specified directory.", "No Videos Found", JOptionPane.INFORMATION_MESSAGE);
                        log("No video files found in: " + folder.getAbsolutePath());
                    });
                    return;
                }

                Arrays.sort(videoFiles, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
                final int totalFiles = videoFiles.length;
                validFolderPath = folder.getAbsolutePath();

                SwingUtilities.invokeLater(() -> {
                    progressBar.setIndeterminate(false);
                    progressBar.setMinimum(0);
                    progressBar.setMaximum(totalFiles);
                    progressBar.setValue(0);
                    progressBar.setString("0 / " + totalFiles);
                    log("Found " + totalFiles + " video file(s). Extracting metadata...");
                });

                // Bounded extraction pool (2 workers) prevents mechanical HDD head thrashing
                int poolSize = 2;
                ExecutorService extractionPool = Executors.newFixedThreadPool(poolSize);
                List<VideoInfo> extractedLocal = Collections.synchronizedList(new ArrayList<>());
                AtomicInteger completedCount = new AtomicInteger(0);

                try {
                    List<Future<?>> tasks = new ArrayList<>();
                    for (File file : videoFiles) {
                        tasks.add(extractionPool.submit(() -> {
                            VideoInfo info = extractSingleVideo(file);
                            if (info != null) {
                                extractedLocal.add(info);
                            }
                            int current = completedCount.incrementAndGet();
                            SwingUtilities.invokeLater(() -> {
                                progressBar.setValue(current);
                                progressBar.setString(current + " / " + totalFiles);
                            });
                        }));
                    }

                    for (Future<?> task : tasks) {
                        try {
                            task.get();
                        } catch (Exception ignored) {
                        }
                    }
                } finally {
                    extractionPool.shutdownNow();
                }

                // Sort extracted results in consistent filename order
                synchronized (extractedLocal) {
                    extractedLocal.sort(Comparator.comparing(o -> o.fileName != null ? o.fileName.toLowerCase() : ""));
                }

                SwingUtilities.invokeLater(() -> {
                    if (!extractedLocal.isEmpty()) {
                        synchronized (extractedVideoData) {
                            extractedVideoData.clear();
                            extractedVideoData.addAll(extractedLocal);
                        }
                        populateTable();
                        log("Extraction complete. Successfully loaded " + extractedLocal.size() + " of " + totalFiles + " video(s).");
                    } else {
                        log("No video metadata could be extracted from selected directory.");
                        JOptionPane.showMessageDialog(this, "Could not extract metadata from any video files.", "Extraction Notice", JOptionPane.WARNING_MESSAGE);
                    }
                });

            } finally {
                SwingUtilities.invokeLater(() -> {
                    isExtracting = false;
                    loadButton.setEnabled(true);
                    pathTF.setEnabled(true);
                    browseButton.setEnabled(true);
                    loadMI.setEnabled(true);
                    clearTableButton.setEnabled(true);
                    progressBar.setIndeterminate(false);
                    progressBar.setStringPainted(false);
                });
            }
        }, "VideoExtractionDispatcher").start();
    }

    /**
     * Extracts metadata for a single video file using ffprobe.
     * Includes automatic retry with a generous 35-second timeout to handle cold disk spin-ups.
     */
    private VideoInfo extractSingleVideo(File file) {
        VideoInfo info = executeProbe(file, 35);
        if (info == null) {
            // Retry once in case drive was waking up from sleep
            info = executeProbe(file, 35);
        }
        if (info == null) {
            info = new VideoInfo();
            info.fileName = file.getName();
            info.filePath = file.getAbsolutePath();
            info.fileSize = file.length();
        }
        return info;
    }

    private VideoInfo executeProbe(File file, int timeoutSeconds) {
        VideoInfo info = new VideoInfo();
        info.fileName = file.getName();
        info.filePath = file.getAbsolutePath();
        info.fileSize = file.length();

        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    resolvedFFprobePath,
                    "-v", "error",
                    "-threads", "0",
                    "-select_streams", "v:0",
                    "-show_entries", "stream=width,height,codec_name,bit_rate:format=duration,bit_rate",
                    "-of", "json",
                    file.getAbsolutePath()
            );
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);

            process = pb.start();

            byte[] jsonBytes = null;
            final Process procRef = process;
            try (var in = process.getInputStream()) {
                Future<byte[]> readFuture = CompletableFuture.supplyAsync(() -> {
                    try {
                        return in.readAllBytes();
                    } catch (IOException e) {
                        return new byte[0];
                    }
                });

                try {
                    jsonBytes = readFuture.get(timeoutSeconds, TimeUnit.SECONDS);
                    procRef.waitFor(2, TimeUnit.SECONDS);
                } catch (TimeoutException te) {
                    procRef.destroyForcibly();
                    readFuture.cancel(true);
                    log("Extraction timed out for: " + file.getName() + " (retrying or slow disk)");
                    return null;
                }
            }

            if (jsonBytes != null && jsonBytes.length > 0) {
                JsonNode rootNode = JSON_MAPPER.readTree(jsonBytes);

                JsonNode formatNode = rootNode.path("format");
                if (!formatNode.isMissingNode()) {
                    double dur = formatNode.path("duration").asDouble(0.0);
                    info.durationSeconds = (Double.isFinite(dur) && dur > 0.0) ? dur : 0.0;
                    long br = formatNode.path("bit_rate").asLong(0);
                    info.bitRate = Math.max(0L, br);
                }

                JsonNode streamsNode = rootNode.path("streams");
                if (streamsNode.isArray() && !streamsNode.isEmpty()) {
                    JsonNode videoStream = streamsNode.get(0);
                    int width = videoStream.path("width").asInt(0);
                    int height = videoStream.path("height").asInt(0);
                    if (width > 0 && height > 0) {
                        info.resolution = width + "x" + height;
                    }
                    JsonNode codecNode = videoStream.path("codec_name");
                    if (codecNode.isTextual()) {
                        String codec = codecNode.textValue();
                        if (!codec.isEmpty()) {
                            info.videoCodec = codec;
                        }
                    }
                    long streamBitrate = videoStream.path("bit_rate").asLong(0);
                    if (streamBitrate > 0) {
                        info.bitRate = streamBitrate;
                    }
                }

                // Fallback: check stream duration if container duration is missing
                if (info.durationSeconds == 0.0 && streamsNode.isArray() && !streamsNode.isEmpty()) {
                    double streamDur = streamsNode.get(0).path("duration").asDouble(0.0);
                    if (Double.isFinite(streamDur) && streamDur > 0.0) {
                        info.durationSeconds = streamDur;
                    }
                }

                // Estimate overall bitrate if container/stream didn't provide one
                if (info.bitRate == 0 && info.durationSeconds > 0 && info.fileSize > 0) {
                    info.bitRate = Math.round((info.fileSize * 8.0) / info.durationSeconds);
                }
            }
            return info;
        } catch (Exception e) {
            log("Failed to extract info for: " + file.getName() + " (" + e.getMessage() + ")");
            return null;
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private void initTheme() {
        try {
            boolean themeAvailable = false;
            String desiredTheme = "Cupertino Dark";
            for (int i = 0; i < themeCB.getItemCount(); i++) {
                if (themeCB.getItemAt(i).equals(desiredTheme)) {
                    themeAvailable = true;
                    break;
                }
            }
            if (themeAvailable) {
                themeCB.setSelectedItem(desiredTheme);
            } else if (themeCB.getItemCount() > 0) {
                themeCB.setSelectedIndex(0);
            }
        } catch (Exception e) {
            try {
                UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
            } catch (ClassNotFoundException | IllegalAccessException | InstantiationException | UnsupportedLookAndFeelException ex) {
                log("Failed to initialize theme: " + ex.getMessage());
            }
        }
    }

    private boolean isFlatLafAvailable() {
        try {
            Class.forName("com.formdev.flatlaf.FlatLightLaf");
            Class.forName("com.formdev.flatlaf.FlatDarkLaf");
            Class.forName("com.formdev.flatlaf.FlatIntelliJLaf");
            Class.forName("com.formdev.flatlaf.FlatDarculaLaf");
            Class.forName("com.formdev.flatlaf.themes.FlatMacLightLaf");
            Class.forName("com.formdev.flatlaf.themes.FlatMacDarkLaf");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private void populateThemeCB() {
        if (isFlatLafAvailable()) {
            themeCB.addItem("Light");
            themeCB.addItem("Dark");
            themeCB.addItem("IntelliJ");
            themeCB.addItem("Darcula");
            themeCB.addItem("Cupertino Light");
            themeCB.addItem("Cupertino Dark");
        } else {
            themeLabel.setEnabled(false);
            themeCB.setEnabled(false);
            try {
                UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
            } catch (ClassNotFoundException | IllegalAccessException | InstantiationException | UnsupportedLookAndFeelException e) {
                showErrorMessage(e);
            }
        }
    }

    private void showErrorMessage(Exception e) {
        String msg = (e != null && e.getMessage() != null && !e.getMessage().isBlank())
                ? e.getMessage()
                : (e != null ? e.getClass().getSimpleName() : "An unexpected error occurred.");
        JOptionPane.showMessageDialog(this, msg, "Error", JOptionPane.ERROR_MESSAGE);
    }

    private void log(String message) {
        final String newMessage = getDateTime() + "    " + message;

        SwingUtilities.invokeLater(() -> {
            ListModel<String> currentModel = logList.getModel();
            DefaultListModel<String> model;

            if (currentModel instanceof DefaultListModel) {
                model = (DefaultListModel<String>) currentModel;
            } else {
                model = new DefaultListModel<>();
                for (int i = 0; i < currentModel.getSize(); i++) {
                    model.addElement(currentModel.getElementAt(i));
                }
                logList.setModel(model);
            }

            model.addElement(newMessage);

            // Cap logs at 500 lines to avoid excessive memory retention
            if (model.getSize() > 500) {
                model.remove(0);
            }

            int lastIndex = model.getSize() - 1;
            if (lastIndex >= 0) {
                logList.ensureIndexIsVisible(lastIndex);
            }
        });
    }

    private void copyToClipboard(String text) {
        StringSelection selection = new StringSelection(text);
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
                clipboard.setContents(selection, null);
                return;
            } catch (IllegalStateException ex) {
                if (attempt == 1) {
                    log("Failed to access system clipboard: " + ex.getMessage());
                    return;
                }
                try {
                    Thread.sleep(50);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private String getDateTime() {
        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        return now.format(formatter);
    }

    private String resolveFilePath(String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            return null;
        }
        synchronized (extractedVideoData) {
            for (VideoInfo info : extractedVideoData) {
                if (Objects.equals(fileName, info.fileName)) {
                    if (info.filePath != null && !info.filePath.isEmpty() && new File(info.filePath).exists()) {
                        return info.filePath;
                    }
                }
            }
        }
        if (validFolderPath != null && !validFolderPath.isEmpty()) {
            File fallback = new File(validFolderPath, fileName);
            if (fallback.exists()) {
                return fallback.getAbsolutePath();
            }
        }
        return null;
    }

    private String resolveVideoFilePath(VideoInfo info) {
        if (info == null) {
            return null;
        }
        if (info.filePath != null && !info.filePath.isEmpty()) {
            File direct = new File(info.filePath);
            if (direct.exists()) {
                return direct.getAbsolutePath();
            }
        }
        return resolveFilePath(info.fileName);
    }

    private void copySelectedFileNameWithoutExtension() {
        int[] selectedRows = mainTable.getSelectedRows();
        TableModel model = mainTable.getModel();
        if (selectedRows.length > 0 && model.getColumnCount() > 0) {
            List<String> names = new ArrayList<>();
            for (int viewRow : selectedRows) {
                int modelRow = mainTable.convertRowIndexToModel(viewRow);
                if (modelRow < 0 || modelRow >= model.getRowCount()) {
                    continue;
                }
                Object value = model.getValueAt(modelRow, 0);
                if (value != null) {
                    String fullFileName = value.toString();
                    String result = fullFileName;
                    int lastDotIndex = fullFileName.lastIndexOf('.');
                    if (lastDotIndex > 0) {
                        result = fullFileName.substring(0, lastDotIndex);
                    }
                    names.add(result);
                }
            }
            if (!names.isEmpty()) {
                String joined = String.join(System.lineSeparator(), names);
                copyToClipboard(joined);
                log("Copied " + names.size() + " filename(s) without extension.");
            }
        }
    }

    private void copySelectedFileNameWithExtension() {
        int[] selectedRows = mainTable.getSelectedRows();
        TableModel model = mainTable.getModel();
        if (selectedRows.length > 0 && model.getColumnCount() > 0) {
            List<String> names = new ArrayList<>();
            for (int viewRow : selectedRows) {
                int modelRow = mainTable.convertRowIndexToModel(viewRow);
                if (modelRow < 0 || modelRow >= model.getRowCount()) {
                    continue;
                }
                Object value = model.getValueAt(modelRow, 0);
                if (value != null) {
                    names.add(value.toString());
                }
            }
            if (!names.isEmpty()) {
                String joined = String.join(System.lineSeparator(), names);
                copyToClipboard(joined);
                log("Copied " + names.size() + " filename(s) with extension.");
            }
        }
    }

    private void copySelectedFilePath() {
        int[] selectedRows = mainTable.getSelectedRows();
        if (selectedRows.length > 0) {
            List<String> paths = new ArrayList<>();
            TableModel model = mainTable.getModel();
            for (int viewRow : selectedRows) {
                int modelRow = mainTable.convertRowIndexToModel(viewRow);
                String fullPath = null;
                if (model instanceof VideoTableModel vtm) {
                    fullPath = resolveVideoFilePath(vtm.getVideoAt(modelRow));
                } else {
                    String fileName = Objects.toString(model.getValueAt(modelRow, 0), "");
                    fullPath = resolveFilePath(fileName);
                }
                if (fullPath != null) {
                    paths.add(fullPath);
                }
            }
            if (!paths.isEmpty()) {
                String joined = String.join(System.lineSeparator(), paths);
                copyToClipboard(joined);
                log("Copied " + paths.size() + " file path(s).");
            } else {
                log("Error: Source file paths are missing or files do not exist on disk.");
            }
        }
    }

    private void copySelectedItemAsJson() {
        int[] selectedRows = mainTable.getSelectedRows();
        if (selectedRows.length == 0) {
            log("No items selected to copy.");
            return;
        }

        List<VideoInfo> selectedData = new ArrayList<>();
        TableModel model = mainTable.getModel();
        if (model instanceof VideoTableModel vtm) {
            for (int row : selectedRows) {
                int modelRow = mainTable.convertRowIndexToModel(row);
                VideoInfo info = vtm.getVideoAt(modelRow);
                if (info != null) {
                    selectedData.add(info);
                }
            }
        } else {
            synchronized (extractedVideoData) {
                for (int row : selectedRows) {
                    int modelRow = mainTable.convertRowIndexToModel(row);
                    String fileName = Objects.toString(model.getValueAt(modelRow, 0), "");
                    for (VideoInfo info : extractedVideoData) {
                        if (Objects.equals(info.fileName, fileName)) {
                            selectedData.add(info);
                            break;
                        }
                    }
                }
            }
        }

        try {
            String json = JSON_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(selectedData);
            copyToClipboard(json);
            log("Copied JSON data for " + selectedData.size() + " item(s).");
        } catch (JsonProcessingException ex) {
            log("JSON Export failed: " + ex.getMessage());
        }
    }

    private void setupCustomShortcuts() {
        mainTable.getInputMap(javax.swing.JComponent.WHEN_FOCUSED)
                .put(javax.swing.KeyStroke.getKeyStroke("control C"), "customCopy");
        mainTable.getActionMap().put("customCopy", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                copySelectedFileNameWithoutExtension();
            }
        });

        searchTF.getInputMap(javax.swing.JComponent.WHEN_FOCUSED)
                .put(javax.swing.KeyStroke.getKeyStroke("ESCAPE"), "clearSearch");
        searchTF.getActionMap().put("clearSearch", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                searchTF.setText("");
            }
        });
    }

    private void setupTableContextMenu() {
        JPopupMenu popupMenu = new JPopupMenu();

        JMenuItem openFileItem = new JMenuItem("Open File");
        JMenuItem copyNameNoExtItem = new JMenuItem("Copy Filename (No Extension)");
        JMenuItem copyNameWithExtItem = new JMenuItem("Copy Filename (with Extension)");
        JMenuItem copyPathItem = new JMenuItem("Copy File Path");
        JMenuItem copyJsonItem = new JMenuItem("Copy JSON Data");

        openFileItem.addActionListener(e -> openSelectedFile());
        copyNameNoExtItem.addActionListener(e -> copySelectedFileNameWithoutExtension());
        copyNameWithExtItem.addActionListener(e -> copySelectedFileNameWithExtension());
        copyPathItem.addActionListener(e -> copySelectedFilePath());
        copyJsonItem.addActionListener(e -> copySelectedItemAsJson());

        popupMenu.add(openFileItem);
        popupMenu.addSeparator();
        popupMenu.add(copyNameNoExtItem);
        popupMenu.add(copyNameWithExtItem);
        popupMenu.add(copyPathItem);
        popupMenu.addSeparator();
        popupMenu.add(copyJsonItem);

        mainTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                handlePopup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                handlePopup(e);
            }

            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    int row = mainTable.rowAtPoint(e.getPoint());
                    if (row != -1) {
                        openSelectedFile();
                    }
                }
            }

            private void handlePopup(java.awt.event.MouseEvent e) {
                if (e.isPopupTrigger()) {
                    int row = mainTable.rowAtPoint(e.getPoint());
                    if (row != -1) {
                        if (!mainTable.isRowSelected(row)) {
                            mainTable.setRowSelectionInterval(row, row);
                        }
                        popupMenu.show(e.getComponent(), e.getX(), e.getY());
                    }
                }
            }
        });
    }

    private void setupLogContextMenu() {
        JPopupMenu logPopup = new JPopupMenu();
        JMenuItem copyLogItem = new JMenuItem("Copy Selected Log");
        JMenuItem copyAllLogsItem = new JMenuItem("Copy All Logs");
        JMenuItem clearLogsItem = new JMenuItem("Clear Logs");

        copyLogItem.addActionListener(e -> {
            String selected = logList.getSelectedValue();
            if (selected != null) {
                copyToClipboard(selected);
            }
        });

        copyAllLogsItem.addActionListener(e -> {
            ListModel<String> model = logList.getModel();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < model.getSize(); i++) {
                sb.append(model.getElementAt(i)).append(System.lineSeparator());
            }
            if (sb.length() > 0) {
                copyToClipboard(sb.toString());
            }
        });

        clearLogsItem.addActionListener(e -> {
            logList.setModel(new DefaultListModel<>());
        });

        logPopup.add(copyLogItem);
        logPopup.add(copyAllLogsItem);
        logPopup.addSeparator();
        logPopup.add(clearLogsItem);

        logList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                handleLogPopup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                handleLogPopup(e);
            }

            private void handleLogPopup(java.awt.event.MouseEvent e) {
                if (e.isPopupTrigger()) {
                    int index = logList.locationToIndex(e.getPoint());
                    if (index != -1) {
                        logList.setSelectedIndex(index);
                    }
                    logPopup.show(e.getComponent(), e.getX(), e.getY());
                }
            }
        });
    }

    private void openSelectedFile() {
        int selectedRow = mainTable.getSelectedRow();
        if (selectedRow == -1) {
            return;
        }
        TableModel model = mainTable.getModel();
        if (model.getColumnCount() == 0) {
            return;
        }
        int modelRow = mainTable.convertRowIndexToModel(selectedRow);
        if (modelRow < 0 || modelRow >= model.getRowCount()) {
            return;
        }
        String fileName = Objects.toString(model.getValueAt(modelRow, 0), "");
        String fullPath;
        if (model instanceof VideoTableModel vtm) {
            fullPath = resolveVideoFilePath(vtm.getVideoAt(modelRow));
        } else {
            fullPath = resolveFilePath(fileName);
        }

        if (fullPath == null || fullPath.isEmpty()) {
            log("Error: Cannot open file - path is unknown (data may have been loaded from JSON).");
            JOptionPane.showMessageDialog(this, "The file path is unknown. If this data was imported from JSON, the original file path was not saved.", "File Not Found", JOptionPane.WARNING_MESSAGE);
            return;
        }

        File file = new File(fullPath);
        if (!file.exists() || !file.isFile()) {
            log("Error: File does not exist: " + file.getAbsolutePath());
            JOptionPane.showMessageDialog(this, "File does not exist:\n" + file.getAbsolutePath(), "File Not Found", JOptionPane.ERROR_MESSAGE);
            return;
        }

        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file);
                log("Opening file: " + fileName);
            } else if (SystemInfo.isLinux) {
                new ProcessBuilder("xdg-open", file.getAbsolutePath()).start();
                log("Opening file with xdg-open: " + fileName);
            } else if (SystemInfo.isMacOS) {
                new ProcessBuilder("open", file.getAbsolutePath()).start();
                log("Opening file with open: " + fileName);
            } else {
                throw new UnsupportedOperationException("Desktop open action is not supported on this platform.");
            }
        } catch (Exception ex) {
            log("Failed to open file: " + ex.getMessage());
            showErrorMessage(ex);
        }
    }

    /**
     * Checks if ffprobe is accessible asynchronously so startup never blocks the EDT.
     */
    private void checkFFprobeAvailabilityAsync() {
        Thread checkThread = new Thread(() -> {
            boolean available = detectFFprobe();
            if (!available) {
                log("Notice: FFprobe was not found on system PATH. JSON viewer mode active.");
                SwingUtilities.invokeLater(() -> {
                    if (isDisplayable() && isVisible()) {
                        promptFFprobeDownload();
                    }
                });
            }
        }, "FFprobeAvailabilityCheck");
        checkThread.setDaemon(true);
        checkThread.start();
    }

    /**
     * Checks if ffprobe is accessible via system PATH or common install locations
     * and caches the resolved path.
     */
    private boolean detectFFprobe() {
        List<String> candidates = new ArrayList<>();
        if (SystemInfo.isWindows) {
            try {
                Process whereProc = new ProcessBuilder("where", "ffprobe")
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(whereProc.getInputStream(), StandardCharsets.UTF_8))) {
                    String line = reader.readLine();
                    if (line != null && !line.trim().isEmpty() && new File(line.trim()).exists()) {
                        candidates.add(line.trim());
                    }
                }
                whereProc.waitFor(2, TimeUnit.SECONDS);
                if (whereProc.isAlive()) {
                    whereProc.destroyForcibly();
                }
            } catch (Exception ignored) {
            }
            candidates.add("ffprobe");
        } else {
            candidates.add("ffprobe");
            candidates.add("/opt/homebrew/bin/ffprobe");
            candidates.add("/usr/local/bin/ffprobe");
            candidates.add("/usr/bin/ffprobe");
        }

        for (String candidate : candidates) {
            Process process = null;
            try {
                process = new ProcessBuilder(candidate, "-version")
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start();
                boolean finished = process.waitFor(3, TimeUnit.SECONDS);
                if (finished && process.exitValue() == 0) {
                    resolvedFFprobePath = candidate;
                    isFFprobeAvailable = true;
                    return true;
                }
            } catch (Exception ignored) {
            } finally {
                if (process != null && process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        }

        isFFprobeAvailable = false;
        return false;
    }

    private void promptFFprobeDownload() {
        int opt = JOptionPane.showOptionDialog(
                this,
                "FFprobe is required to extract metadata from video files, but was not found on your system PATH.\n\n"
                + "You can still open, view, sort, search, and export JSON files.\n"
                + "However, extracting new video metadata from folders requires FFmpeg/FFprobe.\n\n"
                + "Would you like to open the FFmpeg download page?",
                "FFprobe Missing",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                new String[]{"Download FFmpeg", "Continue in Viewer Mode"},
                "Continue in Viewer Mode"
        );
        if (opt == 0) {
            try {
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().browse(new URI("https://ffmpeg.org/download.html"));
                }
            } catch (Exception ex) {
                log("Failed to open browser: " + ex.getMessage());
            }
        }
    }

    private static void modifyCloseOperation(VideoBrowser comp) {
        WindowListener exitListener = new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                comp.closeWithConfirmation(comp);
            }
        };
        comp.addWindowListener(exitListener);
    }

    private void closeWithConfirmation(Component comp) {
        String message = isExtracting
                ? "Video extraction is currently in progress. Are you sure you want to exit Video Browser?"
                : "Are you sure you want to exit Video Browser?";
        int choice = JOptionPane.showConfirmDialog(
                comp,
                message,
                "Exit Confirmation",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE
        );
        if (choice == JOptionPane.YES_OPTION) {
            System.exit(0);
        }
    }

    /**
     * @param args the command line arguments
     */
    public static void main(String args[]) {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("This application requires a graphical environment.");
            System.exit(1);
        }
        try {
            if (SystemInfo.isLinux) {
                JFrame.setDefaultLookAndFeelDecorated(true);
            }
        } catch (Exception e) {
            System.err.println("Couldn't initiate FlatLaf window decorations: " + e.getMessage());
        }
        FlatLaf.setGlobalExtraDefaults(Map.of(
                "@accentColor", "#9966FF"
        ));

        FlatMacDarkLaf.setup();

        /* Create and display the form */
        java.awt.EventQueue.invokeLater(() -> {
            VideoBrowser vb = new VideoBrowser();
            modifyCloseOperation(vb);
            vb.setLocationRelativeTo(null);
            vb.setVisible(true);
        });
    }

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JRadioButton ascRB;
    private javax.swing.JCheckBox bitrateCB;
    private javax.swing.JButton browseButton;
    private javax.swing.JButton clearSearchButton;
    private javax.swing.JButton clearTableButton;
    private javax.swing.JCheckBox codecCB;
    private javax.swing.JRadioButton desRB;
    private javax.swing.JCheckBox durationCB;
    private javax.swing.JMenu editMenu;
    private javax.swing.JMenuItem exitMI;
    private javax.swing.JMenuItem exportMI;
    private javax.swing.JMenu fileMenu;
    private javax.swing.JButton loadButton;
    private javax.swing.JMenuItem loadMI;
    private javax.swing.JList<String> logList;
    private javax.swing.JScrollPane logListScrollPane;
    private javax.swing.JTable mainTable;
    private javax.swing.JMenuBar menuBar;
    private javax.swing.JTextField pathTF;
    private javax.swing.JProgressBar progressBar;
    private javax.swing.JCheckBox resCB;
    private javax.swing.JButton resetFiltersButton;
    private javax.swing.JLabel searchLabel;
    private javax.swing.JPanel searchPanel;
    private javax.swing.JTextField searchTF;
    private javax.swing.JLabel selectDirectoryLabel;
    private javax.swing.JCheckBoxMenuItem showLogsCBMI;
    private javax.swing.JCheckBoxMenuItem showSearchCBMI;
    private javax.swing.JCheckBox sizeCB;
    private javax.swing.ButtonGroup sortBG;
    private javax.swing.JComboBox<String> sortCB;
    private javax.swing.JLabel sortLabel;
    private javax.swing.JScrollPane tableSP;
    private javax.swing.JComboBox<String> themeCB;
    private javax.swing.JLabel themeLabel;
    private javax.swing.JSeparator themeSeparator;
    // End of variables declaration//GEN-END:variables
}
