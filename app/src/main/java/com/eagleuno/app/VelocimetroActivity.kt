package com.eagleuno.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

class VelocimetroActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Mantém a tela sempre ligada enquanto dirige
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            SpeedRacerTelemetryApp(onBackClick = { finish() })
        }
    }
}

@Composable
fun SpeedRacerTelemetryApp(onBackClick: () -> Unit) {
    val context = LocalContext.current

    // Estados da Telemetria
    var velocidadeKmh by remember { mutableIntStateOf(0) }
    var distanciaMetros by remember { mutableDoubleStateOf(0.0) }
    var tempoDecorridoSegundos by remember { mutableLongStateOf(0L) }
    var direcaoBussola by remember { mutableStateOf("N") }
    var resetTrigger by remember { mutableIntStateOf(0) }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        hasPermission = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    // Cronômetro da viagem
    LaunchedEffect(resetTrigger) {
        tempoDecorridoSegundos = 0L
        val startTime = SystemClock.elapsedRealtime()
        while (true) {
            delay(1000L)
            tempoDecorridoSegundos = (SystemClock.elapsedRealtime() - startTime) / 1000L
        }
    }

    // Listener de GPS de Alta Precisão (100ms)
    DisposableEffect(hasPermission, resetTrigger) {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var lastLocation: Location? = null

        val locationListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val speed = if (location.hasSpeed()) (location.speed * 3.6f).roundToInt() else 0
                // Filtra ruído parado (< 2 km/h zera)
                velocidadeKmh = if (speed < 2) 0 else speed

                lastLocation?.let { prev ->
                    val delta = prev.distanceTo(location)
                    if (delta > 1.5f && velocidadeKmh > 0) {
                        distanciaMetros += delta
                    }
                }
                lastLocation = location

                CoverScreenWidgetProvider.updateAllCoverWidgets(
                    context,
                    velocidadeKmh.toFloat(),
                    distanciaMetros / 1000.0,
                    tempoDecorridoSegundos * 1000L
                )
                NormalWidgetProvider.updateAllWidgets(
                    context,
                    velocidadeKmh.toFloat(),
                    distanciaMetros / 1000.0,
                    tempoDecorridoSegundos * 1000L
                )
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }

        if (hasPermission) {
            try {
                @SuppressLint("MissingPermission")
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    100L, // Resposta ultra-rápida 100ms
                    0f,
                    locationListener
                )
            } catch (_: Exception) {
            }
        }

        onDispose {
            locationManager.removeUpdates(locationListener)
        }
    }

    // Sensor da Bússola
    DisposableEffect(Unit) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

        val sensorListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    val rotationMatrix = FloatArray(9)
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    val orientation = FloatArray(3)
                    SensorManager.getOrientation(rotationMatrix, orientation)
                    var azimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()
                    if (azimuth < 0) azimuth += 360f
                    direcaoBussola = getCardinalDirection(azimuth)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        rotationSensor?.let {
            sensorManager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI)
        }

        onDispose {
            sensorManager.unregisterListener(sensorListener)
        }
    }

    val distanciaFormatada = String.format(Locale("pt", "BR"), "%.2f", distanciaMetros / 1000.0)
    val horas = tempoDecorridoSegundos / 3600
    val minutos = (tempoDecorridoSegundos % 3600) / 60
    val segundos = tempoDecorridoSegundos % 60
    val tempoFormatado = String.format(Locale.US, "%02d:%02d:%02d", horas, minutos, segundos)

    SpeedRacerHudScreen(
        velocidadeKmh = velocidadeKmh,
        distanciaKm = distanciaFormatada,
        tempoViagem = tempoFormatado,
        direcaoBussola = direcaoBussola,
        onBackClick = onBackClick,
        onResetClick = {
            distanciaMetros = 0.0
            velocidadeKmh = 0
            resetTrigger++
        }
    )
}

@Composable
fun SpeedRacerHudScreen(
    velocidadeKmh: Int,
    distanciaKm: String,
    tempoViagem: String,
    direcaoBussola: String,
    onBackClick: () -> Unit,
    onResetClick: () -> Unit
) {
    // Animação contínua do arco-íris RGB nas bordas
    val infiniteTransition = rememberInfiniteTransition(label = "rgb_loop")
    val rgbAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rgb_angle"
    )

    // Pulso de brilho RGB no número da velocidade
    val glowPulse by infiniteTransition.animateFloat(
        initialValue = 18f,
        targetValue = 42f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_pulse"
    )

    // Vibração do emblema Mach 5 quando o carro está andando
    val machVibration by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = if (velocidadeKmh > 0) -4f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 80, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mach_vibration"
    )

    val rgbSpectrum = listOf(
        Color(0xFF00FFFF), // Ciano
        Color(0xFF00FF66), // Verde Neon
        Color(0xFFFFFF00), // Amarelo
        Color(0xFFFF0044), // Vermelho Speed Racer
        Color(0xFFFF00FF), // Magenta
        Color(0xFF00FFFF)
    )

    // Fundo 100% Preto Puro Dark AMOLED (#000000) com borda RGB rotativa
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
            .drawBehind {
                rotate(degrees = rgbAngle) {
                    drawRect(
                        brush = Brush.sweepGradient(rgbSpectrum),
                        style = Stroke(width = 10.dp.toPx())
                    )
                }
            }
            .padding(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 1. TOPO: Botão Voltar, Bússola [ (A) SE ] e Reset
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .border(1.5.dp, Color(0xFFFF0055), CircleShape)
                        .clickable { onBackClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "<", color = Color(0xFFFF0055), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "[ 🧭 $direcaoBussola ]",
                        color = Color(0xFF00FFFF),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    CheckeredFlagIcon()
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .border(1.5.dp, Color(0xFF00FFCC), CircleShape)
                        .clickable { onResetClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "↻", color = Color(0xFF00FFCC), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
            // 2. CENTRO: Velocímetro Chibi Gigante + Divisor Quadriculado + Telemetria + Emblema Mach 5
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                // Esquerda: Número da Velocidade Grande com Aerofólio Chibi e Brilho RGB
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // Mini aerofólio chibi acima do número
                    ChibiSpoilerBadge()
                    Text(
                        text = "$velocidadeKmh",
                        style = TextStyle(
                            fontSize = 112.sp,
                            fontWeight = FontWeight.Black,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color(0xFF00FFFF),
                                    Color(0xFFFFFFFF),
                                    Color(0xFFFF0066)
                                )
                            ),
                            shadow = Shadow(
                                color = Color(0xFF00FFFF),
                                offset = Offset(0f, 0f),
                                blurRadius = glowPulse
                            )
                        )
                    )
                    Text(
                        text = "km/h",
                        color = Color(0xFF00FFCC),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                // Divisor Vertical estilo Faixa de Corrida Speed Racer
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    repeat(7) { index ->
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(10.dp)
                                .background(
                                    if (index % 2 == 0) Color(0xFFFF0044) else Color(0xFF00FFFF),
                                    RoundedCornerShape(2.dp)
                                )
                        )
                    }
                }
                // Direita: Distância, Tempo e Emblema Chibi Mach 5 (M)
                Column(horizontalAlignment = Alignment.Start) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "🛣️ ", fontSize = 16.sp)
                        Text(
                            text = "$distanciaKm km",
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "⏱️ ", fontSize = 16.sp)
                        Text(
                            text = tempoViagem,
                            color = Color(0xFF00FFFF),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    // Emblema Chibi Speed Racer Mach 5 animado
                    Box(modifier = Modifier.offset(y = machVibration.dp)) {
                        SpeedRacerMach5Emblem()
                    }
                }
            }
            // 3. BASE: Barra de 16 Segmentos LED RPM / Shift Light
            SpeedRacerRpmBar(velocidadeKmh = velocidadeKmh, totalSegmentos = 16)
        }
    }
}

@Composable
fun ChibiSpoilerBadge() {
    Canvas(modifier = Modifier.width(90.dp).height(16.dp)) {
        val w = size.width
        val h = size.height
        // Asa do aerofólio neon
        drawLine(
            brush = Brush.horizontalGradient(listOf(Color(0xFFFF0055), Color(0xFF00FFFF))),
            start = Offset(0f, h * 0.3f),
            end = Offset(w, h * 0.3f),
            strokeWidth = 5f,
            cap = StrokeCap.Round
        )
        // Suportes
        drawLine(Color(0xFF00FFFF), Offset(w * 0.25f, h * 0.3f), Offset(w * 0.3f, h), strokeWidth = 4f)
        drawLine(Color(0xFFFF0055), Offset(w * 0.75f, h * 0.3f), Offset(w * 0.7f, h), strokeWidth = 4f)
    }
}

@Composable
fun CheckeredFlagIcon() {
    Canvas(modifier = Modifier.size(20.dp)) {
        val cell = size.width / 4f
        for (row in 0 until 3) {
            for (col in 0 until 4) {
                val isWhite = (row + col) % 2 == 0
                drawRect(
                    color = if (isWhite) Color.White else Color(0xFF00FFFF),
                    topLeft = Offset(col * cell, row * cell),
                    size = Size(cell, cell)
                )
            }
        }
    }
}

@Composable
fun SpeedRacerMach5Emblem() {
    Row(
        modifier = Modifier
            .background(Color(0xFF0D0D0D), RoundedCornerShape(12.dp))
            .border(1.5.dp, Color(0xFFFF0044), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Círculo branco com o icônico "M" vermelho do Mach 5
        Box(
            modifier = Modifier
                .size(26.dp)
                .background(Color.White, CircleShape)
                .border(1.5.dp, Color(0xFFFF0044), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "M",
                color = Color(0xFFFF0033),
                fontWeight = FontWeight.Black,
                fontSize = 15.sp
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Column {
            Text(
                text = "MACH 5",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 11.sp
            )
            Text(
                text = "GO! SPEED",
                color = Color(0xFF00FFFF),
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp
            )
        }
    }
}

@Composable
fun SpeedRacerRpmBar(velocidadeKmh: Int, totalSegmentos: Int = 16) {
    // Escala de 0 a 160 km/h distribuída nos 16 LEDs
    val blocosAtivos = ((velocidadeKmh / 160f) * totalSegmentos).toInt().coerceIn(1, totalSegmentos)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0 until totalSegmentos) {
                val corSegmento = when {
                    i < 5 -> Color(0xFF00FFCC)   // Verde Mint / Ciano
                    i < 10 -> Color(0xFF0099FF)  // Azul Neon
                    i < 13 -> Color(0xFFCC00FF)  // Roxo / Magenta
                    else -> Color(0xFFFF0044)    // Vermelho Mach 5 (Redline)
                }
                val isAtivo = i < blocosAtivos
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(26.dp)
                        .background(
                            color = if (isAtivo) corSegmento else Color(0xFF101010),
                            shape = RoundedCornerShape(4.dp)
                        )
                        .border(
                            width = 1.5.dp,
                            color = corSegmento.copy(alpha = if (isAtivo) 1f else 0.4f),
                            shape = RoundedCornerShape(4.dp)
                        )
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = "🏁 START", color = Color(0xFF00FFCC), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(text = "RPM TURBO 🔥", color = Color(0xFFFF0044), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun getCardinalDirection(azimuth: Float): String {
    val directions = arrayOf("N", "NE", "L", "SE", "S", "SO", "O", "NO")
    val index = ((azimuth + 22.5f) / 45.0f).toInt() % 8
    return directions[index]
}
