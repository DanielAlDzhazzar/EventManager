package com.hfad.eventmanager

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.widget.CalendarView
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.hfad.eventmanager.models.Event
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {

    private val events = mutableListOf<Event>()
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: EventAdapter
    private lateinit var eventTextView: TextView
    private var selectedDate: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        createNotificationChannel()
        checkNotificationPermission()

        val calendarView = findViewById<CalendarView>(R.id.calendarView)
        val addEventButton = findViewById<FloatingActionButton>(R.id.notificationButton)
        recyclerView = findViewById(R.id.recyclerView)
        eventTextView = findViewById(R.id.eventTextView)

        adapter = EventAdapter(mutableListOf(), onEdit = { event ->
            showEditEventDialog(event)
        }, onDelete = { event ->
            events.remove(event)
            saveEvents(events)
            updateEventList()
        })

        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        loadEvents(this)

        calendarView.setOnDateChangeListener { _, year, month, dayOfMonth ->
            selectedDate = String.format("%04d-%02d-%02d", year, month + 1, dayOfMonth)
            updateEventList()
        }

        addEventButton.setOnClickListener {
            if (selectedDate.isNotEmpty()) {
                showAddEventDialog()
            }
        }

        checkExactAlarmPermission()
    }

    private fun checkExactAlarmPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = getSystemService(ALARM_SERVICE) as AlarmManager
            if (!alarmManager.canScheduleExactAlarms()) {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                startActivity(intent)
            }
        }
    }

    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {

                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                }

                try {
                    startActivity(intent)
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(this, "Unable to open notification settings.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }



    private fun showAddEventDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_edit_event, null)
        val titleInput = dialogView.findViewById<EditText>(R.id.titleInput)
        val descriptionInput = dialogView.findViewById<EditText>(R.id.descriptionInput)

        AlertDialog.Builder(ContextThemeWrapper(this, R.style.CustomAlertDialog))
            .setTitle("Add Event")
            .setView(dialogView)
            .setPositiveButton("Add") { _, _ ->
                val title = titleInput.text.toString()
                val description = descriptionInput.text.toString()
                if (title.isNotBlank() && description.isNotBlank()) {
                    val event = Event(events.size + 1, title, description, selectedDate)
                    events.add(event)
                    saveEvents(events)
                    setNotification(event)
                    updateEventList()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setNotification(event: Event) {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(this, NotificationReceiver::class.java).apply {
            putExtra("event_title", event.title)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            event.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val eventTime = dateFormat.parse("${event.date} 18:00")?.time ?: return
        val notificationTime = eventTime - 24 * 60 * 60 * 1000

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            return
        }

        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, notificationTime, pendingIntent)
    }


    private fun showEditEventDialog(event: Event) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_edit_event, null)
        val titleInput = dialogView.findViewById<EditText>(R.id.titleInput)
        val descriptionInput = dialogView.findViewById<EditText>(R.id.descriptionInput)

        titleInput.setText(event.title)
        descriptionInput.setText(event.description)

        AlertDialog.Builder(this)
            .setTitle("Edit Event")
            .setView(dialogView)
            .setPositiveButton("Save") { _, _ ->
                event.title = titleInput.text.toString()
                event.description = descriptionInput.text.toString()
                saveEvents(events)
                updateEventList()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun updateEventList() {
        val filteredEvents = events.filter { it.date == selectedDate }
        adapter.updateData(filteredEvents)
        eventTextView.text = if (filteredEvents.isEmpty()) {
            "No events for this date"
        } else {
            ""
        }
    }

    private fun saveEvents(events: List<Event>) {
        val sharedPreferences = getSharedPreferences("event_prefs", Context.MODE_PRIVATE)
        val editor = sharedPreferences.edit()
        val gson = Gson()
        val json = gson.toJson(events)
        editor.putString("events_list", json)
        editor.apply()
    }

    private fun loadEvents(context: Context) {
        val sharedPreferences = context.getSharedPreferences("event_prefs", Context.MODE_PRIVATE)
        val gson = Gson()
        val json = sharedPreferences.getString("events_list", null)
        val type = object : TypeToken<List<Event>>() {}.type
        if (json != null) {
            events.clear()
            events.addAll(gson.fromJson(json, type))
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            "event_channel",
            "Event Notifications",
            NotificationManager.IMPORTANCE_HIGH
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }
}
