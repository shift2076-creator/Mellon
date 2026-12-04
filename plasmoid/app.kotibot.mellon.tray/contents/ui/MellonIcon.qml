import QtQuick
import org.kde.kirigami as Kirigami

// The mark in the panel's text colour, with a badge whose shape tells the states apart.
Item {
    id: icon
    property string health: "unknown"
    readonly property bool badged: ["attention", "nophone", "fault"].indexOf(health) >= 0

    Kirigami.Icon {
        anchors.fill: parent
        source: Qt.resolvedUrl("../icons/mark.svg")
        isMask: true
        color: icon.health === "waiting" ? Kirigami.Theme.highlightColor : Kirigami.Theme.textColor
        opacity: ["ready", "attention", "fault", "waiting"].indexOf(icon.health) >= 0 ? 1 : 0.45

        // Pulses while a finger is wanted.
        SequentialAnimation on scale {
            running: icon.health === "waiting"
            loops: Animation.Infinite
            alwaysRunToEnd: true
            NumberAnimation { to: 0.75; duration: 450 }
            NumberAnimation { to: 1; duration: 450 }
        }
    }
    Kirigami.Icon {
        anchors.fill: parent
        visible: icon.badged
        source: icon.badged ? Qt.resolvedUrl("../icons/badge-" + icon.health + ".svg") : ""
    }
}
