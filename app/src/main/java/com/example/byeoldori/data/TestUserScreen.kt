package com.example.byeoldori.data

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.byeoldori.data.local.datastore.TokenDataStore
import com.example.byeoldori.data.model.common.ApiResponse
import com.example.byeoldori.data.model.dto.*
import com.example.byeoldori.data.repository.UserRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.*
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import javax.inject.Inject
import java.io.*
import okhttp3.RequestBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull

// UI 상태 정의
sealed class UserUiState {
    object Idle : UserUiState()
    object Loading : UserUiState()
    data class Success<T>(val data: T) : UserUiState()
    data class Error(val message: String) : UserUiState()
}

@HiltViewModel
class UserViewModel @Inject constructor(
    private val repo: UserRepository,
    private val tokenStore: TokenDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow<UserUiState>(UserUiState.Idle)
    val uiState: StateFlow<UserUiState> = _uiState

    private val _userProfile = MutableStateFlow<UserProfile?>(null)
    val userProfile: StateFlow<UserProfile?> = _userProfile

    init {
        // 앱 어디에서든 이 VM이 만들어지면 즉시 내 프로필 가져오기
        viewModelScope.launch { getMyProfile() }
    }

    fun getMyProfile() = viewModelScope.launch {
        _uiState.value = UserUiState.Loading
        try {
            val res: ApiResponse<UserProfile> = repo.getMyProfile()
            if (res.success) {
                _userProfile.value = res.data
                _uiState.value = UserUiState.Success(res.data)
            } else {
                _uiState.value = UserUiState.Error(res.message)
            }
        } catch (e: Exception) {
            _uiState.value = UserUiState.Error(e.message ?: "알 수 없는 오류")
        }
    }

    fun updateMe(profile: UpdateUserProfile) = viewModelScope.launch {
        _uiState.value = UserUiState.Loading
        try {
            val res = repo.updateMe(profile)
            if (res.success) {
                _uiState.value = UserUiState.Success("프로필 수정 성공")
            } else {
                 getMyProfile()
                _uiState.value = UserUiState.Error(res.message)
            }
        } catch (e: Exception) {
            _uiState.value = UserUiState.Error(e.message ?: "알 수 없는 오류")
        }
    }

    fun resign() = viewModelScope.launch {
        _uiState.value = UserUiState.Loading
        try {
            val res = repo.resign()
            if (res.success) {
                _uiState.value = UserUiState.Success("회원 탈퇴 완료")
            } else {
                _uiState.value = UserUiState.Error(res.message)
            }
        } catch (e: Exception) {
            _uiState.value = UserUiState.Error(e.message ?: "알 수 없는 오류")
        }
    }

    fun logOut() = viewModelScope.launch {
        try {
            repo.logOut()
            tokenStore.clear()
            _uiState.value = UserUiState.Success("로그아웃 완료")
        } catch (e: Exception) {
            tokenStore.clear()
            _uiState.value = UserUiState.Error(e.message ?: "로그아웃 실패")
        }
    }

    private suspend fun uriToPart(ctx: Context, uri: Uri): MultipartBody.Part =
        withContext(Dispatchers.IO) {
            val contentResolver = ctx.contentResolver
            val type = contentResolver.getType(uri) ?: "image/*"
            val fileName = "profile_${System.currentTimeMillis()}.jpg"
            val cacheFile = File(ctx.cacheDir, fileName)
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(cacheFile).use { output -> input.copyTo(output) }
            }
            val body: RequestBody = cacheFile.asRequestBody(type.toMediaTypeOrNull())
            MultipartBody.Part.createFormData("image", fileName, body)
        }

    fun uploadProfileImage(ctx: Context, uri: Uri) = viewModelScope.launch {
        _uiState.value = UserUiState.Loading
        try {
            val part = uriToPart(ctx, uri)
            val res = repo.uploadProfileImage(part)
            if (res.success) {
                // 최신 프로필 다시 조회해서 UI 갱신
                getMyProfile()
                _uiState.value = UserUiState.Success("프로필 이미지 업로드 성공")
            } else {
                _uiState.value = UserUiState.Error(res.message)
            }
        } catch (e: Exception) {
            _uiState.value = UserUiState.Error(e.message ?: "업로드 실패")
        }
    }

}

@Composable
fun TestUserScreen(
    vm: UserViewModel = hiltViewModel()
) {
    val state by vm.uiState.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text("👤 사용자 테스트 UI", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))

        when (state) {
            is UserUiState.Idle -> Text("대기 중…")
            is UserUiState.Loading -> CircularProgressIndicator()
            is UserUiState.Error -> Text(
                "에러: ${(state as UserUiState.Error).message}",
                color = MaterialTheme.colorScheme.error
            )
            is UserUiState.Success<*> -> {
                val data = (state as UserUiState.Success<*>).data
                when (data) {
                    is UserProfile -> {
                        Text("닉네임: ${data.nickname ?: "-"}")
                    }
                    else -> Text(data.toString())
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // 버튼들
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Button(onClick = { vm.getMyProfile() }) { Text("내 프로필") }
            Button(onClick = { vm.logOut() }) { Text("로그아웃") }
        }

        Spacer(Modifier.height(12.dp))

        // 프로필 수정용 입력창
        var nickname by remember { mutableStateOf("") }

        OutlinedTextField(
            value = nickname,
            onValueChange = { nickname = it },
            label = { Text("닉네임") },
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = {
                vm.updateMe(UpdateUserProfile(nickname = nickname.ifBlank { null }))
                nickname = ""
            },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        ) {
            Text("프로필 수정")
        }

        Spacer(Modifier.height(12.dp))

        Button(
            onClick = { vm.resign() },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("회원 탈퇴", color = MaterialTheme.colorScheme.onError)
        }
    }
}
