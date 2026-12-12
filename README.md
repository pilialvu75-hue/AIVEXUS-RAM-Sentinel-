# AIVEXUS RAM Sentinel — 1.0.1

Monitor indipendente da AI Orchestrator per Android 11 o superiore. Niente root.
Il monitor non usa Internet; solo il tasto **Aggiorna** consulta GitHub, su richiesta.

## Collaudo sul Galaxy S24 FE

1. Installa **RAM Sentinel Collaudo** (pacchetto separato) senza rimuovere la versione in uso. Prima di avviare il collaudo, ferma il monitor nella vecchia app.
2. Avvia il monitor, lascia attiva la notifica e usa normalmente il telefono. Prova anche qualche minuto con schermo spento. Non saturare deliberatamente il telefono.
3. Controlla se lo storico copre il periodo mentre l’app è chiusa, prima e dopo un’eventuale uscita di Orchestrator o ChatGPT. Annota l’ora: Sentinel misura la RAM del sistema, non la RAM delle singole app.
4. Tocca **Diagnostics: esporta report filtrato** e scegli la cartella in cui salvare il file. Non viene caricato su Internet. Ferma il monitor alla fine della prova.

Il monitor campiona a 15 s nel verde, 8 s in attenzione, 3 s in critico. Conserva fino a 120 campioni. Registra automaticamente l’ultimo episodio critico e l’ultima chiusura di Sentinel riferita da Android, in due file privati e limitati; se Android arresta Sentinel mancano le misure di quell’intervallo. Il report filtrato esclude nomi delle app, identificativi e log. Se non c’è un incidente salvato, esporta i campioni correnti. Il pulsante TXT separato apre il selettore file di Android. Il servizio usa il tipo Android specialUse per il monitoraggio esplicito, non dataSync; i limiti del dispositivo continuano ad applicarsi.

Il valore arancione segnala RAM del sistema ridotta, non una diagnosi di ChatGPT. L’elenco delle app recenti è facoltativo e locale: non misura la loro RAM. Le misure tecniche (swap, heap, PSS di Sentinel) sono su richiesta. Il consumo reale va confrontato sul telefono con il monitor disattivato. L’invio a Diagnostics condiviso richiede ancora un canale autenticato per Sentinel; nessun token deve essere inserito nell’APK.

## Compilazione e Aggiorna

JDK 17, SDK 34, Build Tools 34.0.0, Gradle 8.7. Il workflow **Build APK RAM Sentinel** esegue i test unitari e produce l’APK separato **aivexus-ram-sentinel-pilot-apk**. L’identità debug è effimera: non va usata per pubblicare un aggiornamento.

Per preparare la prima copia stabile, il proprietario custodisce una chiave di firma e configura l’ambiente GitHub `sentinel-release`, limitato a main. Segreti: `SENTINEL_KEYSTORE_B64`, `SENTINEL_KEYSTORE_PASSWORD`, `SENTINEL_KEY_ALIAS`, `SENTINEL_KEY_PASSWORD`. Variabile (pubblica, non segreta): `SENTINEL_CERT_SHA256`, fingerprint verificato dal proprietario. Non condividere la chiave o le password in chat, in Git o negli artefatti. Non sostituire la firma se la copia sul dispositivo ne usa già una stabile.

**RAM Sentinel signed candidate** produce solo un artefatto verificato, senza pubblicare. Prima della distribuzione, qualifica l’installazione iniziale e il passaggio a un secondo APK con stessa firma e build crescente. La prima copia stabile può non aggiornare una copia debug con firma diversa. Conservare il report prima di un’eventuale migrazione concordata.

Il tasto **Aggiorna** nella copia di produzione legge il feed GitHub. Convenzione del canale: prerelease visibile con tag `sentinel-android-beta-<versionCode>`, asset esatto `RAM-Sentinel-Android-beta.apk`, dimensione e digest GitHub SHA-256. L’app accetta solo un APK non debuggabile del suo pacchetto, firmato con lo stesso certificato e con build coincidente e maggiore. Non modifica il numero installato: lo aggiorna il programma d’installazione Android. La copia di collaudo non mostra il pulsante.
