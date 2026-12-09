import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;

public class WhoisClient {
   //Seding Request
   //get socket output stream
   public static void main(String[] args) throws Exception {
    try(var socket = new Socket("127.0.0.1", 21043)){
        
        //sending

        //String userID = "alice";
        //String request = userID + "\r\n";
        //writes user as ASCII bytes to the output stream
        OutputStream out = socket.getOutputStream();
        //socket.getOutputStream().write(request.getBytes("ASCII"));
        //socket.getOutputStream().flush();
        out.write("registered-test\r\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        out.flush();

        //Reading until EOF
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        InputStream input = socket.getInputStream();

        byte[] chunk = new byte[1024];
        int bytesRead;
        while ((bytesRead = input.read(chunk)) != -1) {
            buffer.write(chunk, 0, bytesRead);
            if (buffer.size() > 8192) {
                throw new IOException("WHOIS response too large");
            }

        }
        String response = buffer.toString(StandardCharsets.US_ASCII);
        
        //Tier print

        String tier = null;
        for (String line : response.split("\r?\n")) {
            String trimmed = line.trim();
            if (trimmed.toLowerCase().startsWith("tier:")) {
                tier = trimmed.substring(5).trim();
                break;
            }
        }
        System.out.println("\n--- EXTRACTED Tier ---");
        System.out.print(response);

    }

   }

}
