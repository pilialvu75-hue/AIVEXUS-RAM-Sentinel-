# Nucleo RAM Sentinel riutilizzabile (Android)

Il futuro componente opzionale di AIVEXUS Starter Pack può riusare i due sorgenti
`RamReading.kt` e `RamSnapshotProbe.kt` del package
`com.aivexus.ramsentinel`, insieme ai test JVM `RamReadingPolicyTest.kt`.
La stessa lettura e politica sono usate dal monitor e dalla schermata standalone.

Il consumatore Android (minSdk 23 per la lettura; standalone minSdk 30) può
compilare i due file nello stesso modulo e richiamare
`RamSnapshotProbe.read(context)` una sola volta, ad esempio in un'azione esplicita.
La lettura può fallire: gestire l'eccezione e non presentare una misura inventata.
Non servono permessi aggiuntivi, dipendenze esterne, thread, timer, servizi,
notifiche, file, accesso alle app installate, aggiornamenti né Internet.
Non importare i file relativi a servizio, diagnostica e OTA solo per leggere RAM.

`RamReading.pressure` e `RamReading.estimatedAiBudgetMb` mantengono le soglie
storiche (valori in MiB, margine AI stimato, non una garanzia di allocazione).
Il risultato è una fotografia istantanea e non un'indicazione di monitor
attivo. Nessuna raccolta continua o misurazione di altre app. 

Questa estrazione non modifica le app esistenti, il generatore Starter Pack,
né il pacchetto/firma/versione standalone. L'integrazione opzionale nel
generatore va testata separatamente prima del rilascio, senza abilitazione automatica.
