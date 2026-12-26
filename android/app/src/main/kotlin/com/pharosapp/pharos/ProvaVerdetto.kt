package com.pharosapp.pharos.logic

object ProvaVerdetto {
    private var ok = 0; private var ko = 0
    private fun v(t: String, a: Any?, b: Any?) {
        if (a == b) { ok++; println("   OK    $t  (atteso=$a avuto=$b)") }
        else { ko++; println("   FAIL  $t  (atteso=$a avuto=$b)") }
    }
    private fun fin(asse: Double, snr: Double, voto: Int) = EsitoSottoFinestra(
        campioniGiro=100, campioniAcc=100, durataS=2.0,
        imbardataMedia=0.0, imbardataErr=0.001, imbardataAmp=0.0,
        omegaPerpMedia=0.0, omegaPerpAmp=0.0, dThetaRad=0.0, rettilineita=0.3,
        aLatMedia=0.0, aLatErr=0.01, aLongMedia=0.5, aLongErr=0.01,
        rollioMedio=0.0, beccheggioMedio=0.0, origineMarcia=OrigineMarcia.ACCELERAZIONE,
        votoCurva=voto, vStimataMs=Double.NaN, assettoCompatibile=true,
        imbardataCompatibile=true, zMotoNetto=Double.NaN, sigmaThetaRad=0.020,
        aMediaEst=0.4, aMediaNord=0.3, snrMoto=snr,
        assePcaEst=Math.cos(Math.toRadians(asse)), assePcaNord=Math.sin(Math.toRadians(asse)),
        rapportoPca=3.0, sigmaAsseRad=Math.toRadians(2.0), campioniAsse=1000,
        zTachimetroEpisodio=Double.NaN, frazioneAssetto=Double.NaN,
        dVLongFinestra=1.0, dVPcaFinestra=0.8, dVErrFinestra=0.1)

    fun esegui() {
        println("\n=== PROVA DEL VERDETTO ESPLICITO ===")
        val m = MotoreDecisione(); val r = kotlin.random.Random(3)
        var t = 0L; var a = 20.0
        var ultima: Decisione? = null
        repeat(400) { i ->
            a = (a + r.nextDouble(-3.0, 3.0)).mod(180.0)
            val voto = if (r.nextDouble() < 0.33) (if (r.nextDouble() < 0.59) 1 else -1) else 0
            ultima = m.osserva(fin(a, if (i % 2 == 0) 4.0 else 1.0, voto), 6.0, Double.NaN, t)
            t += 2000L
        }
        println("   in marcia: stato=${ultima?.stato} episodio=${ultima?.episodioAperto}")
        v("in marcia il motore BLOCCA", true, ultima?.bloccaSocial)
        v("e AFFERMA il viaggio", true, ultima?.veicoloAffermatoOra)

        val q = m.osserva(null, 1.1, Double.NaN, t); t += 2000L
        println("   quiete   : stato=${q.stato} quiete=${q.quiete}")
        v("alla PRIMA quiete il verdetto DECADE subito", false, q.veicoloAffermatoOra)

        println("   nota: stato ancora=${q.stato}, ma non afferma piu'")

        repeat(60) { m.osserva(null, 1.1, Double.NaN, t); t += 2000L }
        val f = m.osserva(null, 1.1, Double.NaN, t)
        v("a tragitto finito l'episodio e' chiuso", false, f.episodioAperto)
        v("e il verdetto resta caduto", false, f.veicoloAffermatoOra)
        v("e non blocca piu'", false, f.bloccaSocial)

        println(if (ko == 0) "\n>>> ProvaVerdetto: $ok passati, 0 falliti"
                else "\n>>> ProvaVerdetto: $ok passati, $ko FALLITI")
        if (ko > 0) throw AssertionError("ProvaVerdetto: $ko falliti")
    }
}
fun main() = ProvaVerdetto.esegui()
