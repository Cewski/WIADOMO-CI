# Reguły R8 dla aplikacji Wiadomości.
#
# Build release przez Gradle (assembleRelease) dokłada reguły
# z manifestu automatycznie, ale legacy build-release-legacy.sh
# woła R8 bezpośrednio, bez Gradle. Każdy komponent z
# AndroidManifest.xml musi być tu wypisany jawnie — inaczej R8
# zmieni mu nazwę albo usunie go i system nie utworzy komponentu
# (brak odbioru SMS/MMS, brak alarmów po restarcie, crash przy
# otwarciu ekranu). Przy dodawaniu komponentu do manifestu dopisz
# go także tutaj.
#
# UI jest budowane programowo (brak layoutów XML), nie ma refleksji
# ani serializacji po nazwach klas, więc dodatkowe reguły keep dla
# widoków/modeli nie są potrzebne.

# --- Aktywności (AndroidManifest.xml) ---
-keep class pl.piotr.wiadomosci.MainActivity { *; }
-keep class pl.piotr.wiadomosci.ComposeActivity { *; }
-keep class pl.piotr.wiadomosci.ConversationActivity { *; }
-keep class pl.piotr.wiadomosci.SettingsActivity { *; }
-keep class pl.piotr.wiadomosci.TrashActivity { *; }
-keep class pl.piotr.wiadomosci.ScheduledActivity { *; }
-keep class pl.piotr.wiadomosci.PhotoViewerActivity { *; }
-keep class pl.piotr.wiadomosci.AboutActivity { *; }
-keep class pl.piotr.wiadomosci.SimPickerActivity { *; }

# --- Usługi (JobScheduler + RESPOND_VIA_MESSAGE) ---
-keep class pl.piotr.wiadomosci.ScheduledJobService { *; }
-keep class pl.piotr.wiadomosci.MmsDownloadJobService { *; }
-keep class pl.piotr.wiadomosci.BackupJobService { *; }
-keep class pl.piotr.wiadomosci.ReminderJobService { *; }
-keep class pl.piotr.wiadomosci.RespondService { *; }

# --- Odbiorniki broadcastów (SMS/MMS, alarmy, boot, powiadomienia) ---
-keep class pl.piotr.wiadomosci.SmsReceiver { *; }
-keep class pl.piotr.wiadomosci.MmsReceiver { *; }
-keep class pl.piotr.wiadomosci.DeliveryReceiver { *; }
-keep class pl.piotr.wiadomosci.MmsStatusReceiver { *; }
-keep class pl.piotr.wiadomosci.NotificationActionReceiver { *; }
-keep class pl.piotr.wiadomosci.ScheduledReceiver { *; }
-keep class pl.piotr.wiadomosci.ReminderReceiver { *; }
-keep class pl.piotr.wiadomosci.BootReceiver { *; }

# --- Dostawca plików PDU MMS ---
-keep class pl.piotr.wiadomosci.MmsFileProvider { *; }

# Czytelne ślady błędów po minifikacji (numery linii w stack trace).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-dontwarn android.**
