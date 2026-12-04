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
        color: Kirigami.Theme.textColor
        opacity: icon.health === "ready" || icon.health === "attention" || icon.health === "fault" ? 1 : 0.45
    }
    Kirigami.Icon {
        anchors.fill: parent
        visible: icon.badged
        source: icon.badged ? Qt.resolvedUrl("../icons/badge-" + icon.health + ".svg") : ""
    }
}
