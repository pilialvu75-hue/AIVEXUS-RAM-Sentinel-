# AIVEXUS RAM Sentinel — 1.0.0

Applicazione diagnostica Android indipendente per Samsung Galaxy S24 FE (8 GB RAM).
Package com.aivexus.ramsentinel; Android 11 o superiore (minSdk 30).
Non richiede root, accesso a Internet o accessibilità. Non modifica AIVEXUS AI Orchestrator.

## Compilazione GitHub Actions (consigliata)

Apri Actions > Build APK RAM Sentinel. Il workflow parte su push a main oppure manualmente via Run workflow. Quando il job risulta verde, apri la run e scarica l'artifact aivexus-ram-sentinel-debug-apk. Estrai l'archivio artifact per ottenere app-debug.apk. Trasferisci l'APK al Galaxy S24 FE e aprilo. Se Android lo richiede, consenti l'installazione da quella specifica app (es. Archivio/My Files). Verifica la provenienza dell'APK prima di installarlo.

Il workflow installa JDK 17, Android SDK 34, Build Tools 34.0.0 e Gradle 8.7; compila assembleDebug e carica il solo APK. Non crea una release pubblica. Il debug APK viene firmato con una chiave debug: una build successiva su un runner differente potrebbe avere una firma differente, quindi potrebbe non essere installabile come aggiornamento. Per futuri aggiornamenti regolari occorre una chiave di firma stabile, gestita in modo sicuro.

## Compilazione locale (Windows/ASUS, macOS o Linux)

Prerequisiti: JDK 17, Android SDK Platform 34 e Build Tools 34.0.0 (installabili da Android Studio > SDK Manager), Gradle 8.7 nel PATH. Configurare ANDROID_HOME oppure creare local.properties con il percorso reale dell'SDK. Su Windows usare ad esempio sdk.dir=C:/Users/NOME/AppData/Local/Android/Sdk, sostituendo NOME e adattando il percorso reale. Accettare le licenze SDK.

Eseguire gradle --version e gradle assembleDebug nella cartella che contiene settings.gradle.kts.
Output: app/build/outputs/apk/debug/app-debug.apk.
La configurazione del wrapper è inclusa, non il JAR binario o gli script wrapper. Il workflow non dipende dal wrapper. Per generarli con Gradle 8.7: gradle wrapper --gradle-version 8.7 --distribution-type bin. Poi gradlew.bat assembleDebug su Windows, ./gradlew assembleDebug su Linux/macOS.

## Primo test su S24 FE

1. Avvia Sentinel e autorizza le notifiche; premi Avvia Monitoraggio Foreground.
2. Annota RAM disponibile e budget indicativo a riposo. Apri AIVEXUS mantenendo la notifica di Sentinel attiva.
3. Ripeti un test LOCAL e poi HYBRID con lo stesso modello; osserva il valore disponibile prima, durante e dopo ogni test. Confronta con i log di AIVEXUS.
4. Torna a Sentinel, esporta il report e ferma il servizio per evitare il polling continuo.

Il report viene scritto nella directory privata esterna dell'app (tipicamente /storage/emulated/0/Android/data/com.aivexus.ramsentinel/files/ram_sentinel_report.txt) oppure in quella interna, se la prima non è disponibile. Android può impedire l'apertura della directory tramite file manager. In quel caso usa ADB, se l'archivio esterno è disponibile:

    adb pull /sdcard/Android/data/com.aivexus.ramsentinel/files/ram_sentinel_report.txt .
    adb shell dumpsys activity exit-info > exit-info.txt

Per il debug USB occorre attivare Opzioni sviluppatore e autorizzare il proprio computer. Il comando exit-info può contenere informazioni di altre app: non condividere il report integrale senza verificarlo.

## Limiti diagnostici (codice originale mantenuto)

- PSS e native heap appartengono a Sentinel, non al processo AI Orchestrator. Lo storico delle terminazioni riguarda solo il proprio pacchetto.
- ActivityManager.MemoryInfo.totalMem è la RAM accessibile al sistema, non necessariamente gli 8 GB nominali. I valori espressi come MB nel codice sono calcolati in MiB.
- Il budget è una stima euristica (availMem - threshold - 450 MiB, minimo zero), non una garanzia contro LMKD o crash Vulkan; non include necessariamente tutta la memoria GPU e i picchi di allocazione. La soglia threshold è una soglia di bassa memoria riportata dal framework, non una soglia LMKD universale.
- SwapTotal è capacità di swap, non prova dell'effettivo utilizzo né misura esclusiva della zRAM. Se /proc/meminfo non è leggibile, il codice originale mostra valori zero anziché un indicatore non disponibile.
- Le callback onTrimMemory storiche possono non essere consegnate sulle versioni Android recenti. Il servizio dataSync è quello richiesto, ma per un monitor permanente va rivalutato il tipo FGS e le restrizioni Android recenti.
- La notifica aggiorna i valori ogni 3 secondi; la schermata campiona ogni 2 secondi quando visibile. Il codice non registra su disco una serie temporale durante il foreground: l'esportazione è un'istantanea con gli ultimi 20 eventi dell'Activity. Non va interpretata come storico completo dei picchi.
- Sentinel stesso usa RAM e CPU: confrontare anche un test senza Sentinel. Nessuna ottimizzazione automatica, kill di altre app, riduzione automatica del contesto o intervento su RAM Plus viene eseguito.

## Verifiche

Parser Kotlin, XML e YAML eseguiti durante la preparazione ZIP. Build reale demandata alla CI; nessun test su dispositivo ancora. Correzioni: namespace XML ufficiale; sequenze Kotlin non valide sostituite con |; costanti TRIM_MEMORY_* qualificate con ComponentCallbacks2; installazione SDK e Gradle esplicite nel workflow, permessi CI minimi e upload fallisce se l'APK è assente. Versioni, package, soglie, logica diagnostica e frequenze originali mantenute.

### Esportazione privata

**Esporta Report Diagnostico** apre il gestore file Android: scegli la cartella
(ad esempio Download). Il report .txt ha data e ora nel nome, e la conferma
appare dopo la scrittura. Il report non viene caricato su Diagnostics o inviato
ad altri servizi da questa versione. Le misure mancanti sono indicate come n/d;
la cronologia riguarda solo RAM Sentinel.


## Collaudo della bozza sul Galaxy S24

- Il servizio, separato da AI Orchestrator, campiona sul proprio thread a 15 s in condizioni normali, 8 s in attenzione, 3 s in condizioni critiche. Conserva fino a 120 campioni in archivio interno, riscritto al cambio di livello o circa ogni 30 s. Se Android ferma anche Sentinel, non sono possibili misure durante l'interruzione; verificare la presenza di buchi, senza ricostruirli.
- L'indicatore principale usa testo oltre al colore. Verificare luce/tema scuro e la scritta Critico in rosso. Non aprire app a caso né saturare deliberatamente un telefono d'uso quotidiano per provocare un arresto: usare un evento spontaneo o un dispositivo di prova.
- Premere Avvia, usare il telefono normalmente, annotare l'ora di una chiusura di Orchestrator o ChatGPT e riaprire Sentinel. Confrontare i campioni prima e dopo l'orario. Controllare che campionamento e consumo di Sentinel siano misurabili con schermo spento e alla riapertura, inclusi eventuali limiti Android al servizio.
- L'accesso ai dati di utilizzo è facoltativo e disattivato nella vista per impostazione iniziale. Mostra localmente fino a tre passaggi recenti in primo piano. Non identifica tutte le app residenti e non attribuisce la RAM o la causa di un arresto alle app esterne.
- Esportare con **Salva report filtrato per Diagnostics** per ispezionare il JSON locale: solo versione numerica, orari, livello, RAM libera, soglia e motivi noti delle uscite di Sentinel. Nessun identificativo del telefono, nome di app, testo o log. Questo formato è un'anteprima locale: non dispone ancora di coda né di invio, né di un namespace produttore accettato sul servizio condiviso.
- Il workflow esegue test unitari del filtro e compila un APK debug. La firma di prova non garantisce un aggiornamento dell'app già installata. Non disinstallare l'app corrente per provare questa bozza.

Se l'aggiornamento della notifica fallisce mentre il servizio è attivo, la raccolta continua: un nuovo tentativo di pubblicazione è ammesso dopo almeno 30 s. La schermata riusa il campione quando il monitor è attivo. PSS di Sentinel, heap e swap sono a richiesta nella vista tecnica, al massimo ogni 30 secondi. La beta finale richiede una firma stabile; il collaudo con pacchetto diverso non sostituisce la versione già installata.
