import QtQuick
import QtQuick.Controls as QQC2
import org.kde.kirigami as Kirigami
import org.kde.kcmutils as KCM

KCM.SimpleKCM {
    property alias cfg_notify: notify.checked
    property alias cfg_interval: interval.value

    Kirigami.FormLayout {
        QQC2.CheckBox {
            id: notify
            Kirigami.FormData.label: i18n("Notifications:")
            text: i18n("Tell me when Mellon stops being ready")
        }
        QQC2.SpinBox {
            id: interval
            Kirigami.FormData.label: i18n("Check every (seconds):")
            from: 5
            to: 300
        }
    }
}
