import QtQuick
import QtQuick.Layouts
import org.kde.plasma.plasmoid
import org.kde.plasma.core as PlasmaCore
import org.kde.plasma.components as PC3
import org.kde.plasma.plasma5support as Plasma5Support
import org.kde.kirigami as Kirigami

PlasmoidItem {
    id: root

    // Only these fixed strings, and server names that pass aliasOk, ever reach the shell.
    readonly property string helper: "python3 -I \"$HOME/.local/libexec/mellon-status.py\" "
    readonly property var silent: ({
        state: "unknown", title: i18n("Checking…"), subtitle: "",
        rows: [], servers: [], canShowApp: false, canUnlock: false
    })
    property var info: silent
    property string busy: ""
    property bool waiting: false
    property string watching: ""
    readonly property string health: waiting ? "waiting" : info.state
    readonly property string shownTitle: waiting ? i18n("Waiting for fingerprint") : info.title
    readonly property string shownSubtitle: waiting ? i18n("Touch the sensor on the phone") : info.subtitle

    function aliasOk(name) {
        return /^[A-Za-z0-9_][A-Za-z0-9._-]*$/.test(name)
    }
    function refresh() {
        runner.connectSource(helper + "status")
    }
    function act(command) {
        busy = command
        runner.connectSource(helper + command)
    }
    function show(next) {
        const before = info.state
        info = next
        if (Plasmoid.configuration.notify && before === "ready"
                && /^(attention|nophone|fault)$/.test(next.state))
            runner.connectSource(helper + "notify " + next.state)
    }
    // The helper returns only when the answer changes (or after a minute), so this is
    // one sleeping process, not frequent polling.
    function watch() {
        watching = helper + "watch-waiting " + (waiting ? 1 : 0)
        runner.connectSource(watching)
    }
    function parse(text) {
        try {
            const next = JSON.parse(text)
            if (next && next.rows)
                return next
        } catch (e) {
        }
        return Object.assign({}, silent, {
            state: "fault", title: i18n("Status helper did not answer"),
            subtitle: i18n("Is mellon-status.py installed?")
        })
    }

    Plasma5Support.DataSource {
        id: runner
        engine: "executable"
        connectedSources: []
        onNewData: (source, data) => {
            disconnectSource(source)
            if (source === root.watching) {
                const answer = String(data["stdout"]).trim()
                const ok = answer === "0" || answer === "1"
                root.waiting = answer === "1"
                rewatch.interval = ok ? 100 : 30000  // back off if the helper is missing or old
                rewatch.start()
            } else if (source === root.helper + "status") {
                root.show(root.parse(data["stdout"]))
            } else if (source.indexOf(root.helper + "notify ") !== 0) {
                root.busy = ""
                root.refresh()
            }
        }
    }

    Timer {
        id: rewatch
        onTriggered: root.watch()
    }
    Component.onCompleted: watch()

    Timer {
        interval: Math.max(5, Plasmoid.configuration.interval) * 1000
        running: true
        repeat: true
        triggeredOnStart: true
        onTriggered: root.refresh()
    }
    onExpandedChanged: if (expanded) refresh()

    Plasmoid.status: health === "waiting" || health === "attention" || health === "fault"
        ? PlasmaCore.Types.NeedsAttentionStatus : PlasmaCore.Types.ActiveStatus
    toolTipMainText: "Mellon: " + shownTitle
    toolTipSubText: shownSubtitle

    compactRepresentation: MouseArea {
        Accessible.name: root.toolTipMainText
        Accessible.role: Accessible.Button
        onClicked: root.expanded = !root.expanded

        MellonIcon {
            anchors.fill: parent
            health: root.health
        }
    }

    fullRepresentation: Item {
        Layout.minimumWidth: Kirigami.Units.gridUnit * 22
        Layout.preferredWidth: Kirigami.Units.gridUnit * 22
        Layout.minimumHeight: column.implicitHeight + Kirigami.Units.largeSpacing * 2
        Layout.preferredHeight: column.implicitHeight + Kirigami.Units.largeSpacing * 2

        ColumnLayout {
            id: column
            anchors.fill: parent
            anchors.margins: Kirigami.Units.largeSpacing
            spacing: Kirigami.Units.smallSpacing

            RowLayout {
                spacing: Kirigami.Units.largeSpacing
                Rectangle {
                    implicitWidth: Kirigami.Units.iconSizes.huge
                    implicitHeight: Kirigami.Units.iconSizes.huge
                    radius: Kirigami.Units.smallSpacing
                    color: "black"
                    Image {
                        anchors.fill: parent
                        anchors.margins: Kirigami.Units.smallSpacing
                        source: Qt.resolvedUrl("../icons/mark-glow.svg")
                        sourceSize: Qt.size(width, height)
                    }
                }
                ColumnLayout {
                    spacing: 0
                    Kirigami.Heading {
                        Layout.fillWidth: true
                        level: 3
                        wrapMode: Text.Wrap
                        text: root.shownTitle
                    }
                    PC3.Label {
                        Layout.fillWidth: true
                        wrapMode: Text.Wrap
                        opacity: 0.75
                        text: root.shownSubtitle
                    }
                }
            }

            Kirigami.Separator { Layout.fillWidth: true }

            Repeater {
                model: root.info.rows
                RowLayout {
                    id: line
                    required property var modelData
                    spacing: Kirigami.Units.largeSpacing
                    Kirigami.Icon {
                        implicitWidth: Kirigami.Units.iconSizes.small
                        implicitHeight: Kirigami.Units.iconSizes.small
                        source: ({ ok: "dialog-ok", warn: "dialog-warning",
                                   off: "media-playback-pause", err: "dialog-error" })[line.modelData.state]
                        Accessible.name: ({ ok: i18n("OK"), warn: i18n("Needs attention"),
                                            off: i18n("Waiting"), err: i18n("Fault") })[line.modelData.state]
                    }
                    PC3.Label {
                        Layout.preferredWidth: Kirigami.Units.gridUnit * 7
                        font.bold: true
                        text: line.modelData.name
                    }
                    PC3.Label {
                        Layout.fillWidth: true
                        wrapMode: Text.Wrap
                        opacity: 0.75
                        text: line.modelData.detail
                    }
                }
            }

            Kirigami.Separator { Layout.fillWidth: true }

            RowLayout {
                PC3.Button {
                    Layout.fillWidth: true
                    text: i18n("Show Mellon on phone")
                    enabled: root.info.canShowApp && root.busy === ""
                    onClicked: root.act("show-app")
                }
                PC3.Button {
                    Layout.fillWidth: true
                    text: i18n("Unlock wallet")
                    enabled: root.info.canUnlock && root.busy === ""
                    onClicked: root.act("unlock-wallet")
                }
            }
            PC3.Label {
                visible: root.info.servers.length > 0
                opacity: 0.75
                text: i18n("Server shell with fingerprint sudo")
            }
            RowLayout {
                visible: root.info.servers.length > 0
                Repeater {
                    model: root.info.servers.filter(root.aliasOk)
                    PC3.Button {
                        required property string modelData
                        Layout.fillWidth: true
                        text: modelData.replace(/-sudo$/, "")
                        onClicked: root.act("open-ssh " + modelData)
                    }
                }
            }

            Kirigami.Separator { Layout.fillWidth: true }

            RowLayout {
                PC3.Button {
                    Layout.fillWidth: true
                    text: i18n("Restart services")
                    enabled: root.busy === ""
                    onClicked: root.act("restart")
                }
                PC3.Button {
                    Layout.fillWidth: true
                    text: i18n("View log")
                    onClicked: root.act("log")
                }
                PC3.Button {
                    Layout.fillWidth: true
                    text: i18n("Settings")
                    onClicked: Plasmoid.internalAction("configure").trigger()
                }
            }
        }
    }
}
