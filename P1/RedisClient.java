import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.lang.AutoCloseable;
import java.net.Socket;

public class RedisClient {
    public static void main(String[] args) throws Exception {
        String key = "usage:100:alice";
        try(var socket = new Socket("127.0.0.1", 21379)){
            String command = "*2\r\n"
                    + "$4\r\n"
                    + "INCR\r\n"
                    + "$" + key.length() + "\r\n"
                    + key + "\r\n";

            //sending command and reading the redis reply
            OutputStream out = socket.getOutputStream();
            out.write(command.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            //read the reply
            InputStream input = socket.getInputStream();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            int currentByte;
            int previousByte = -1;

            
            //reading input intil \r\n is found
            while ((currentByte = input.read()) != -1) {
                buffer.write(currentByte);
                if (previousByte == '\r' && currentByte == '\n') {
                    break;
                }
                previousByte = currentByte;
               
            }
           
            String response = buffer.toString(StandardCharsets.US_ASCII);
            

            //parse it all into long variable
            long counter = Long.parseLong(response.substring(1, response.length() - 2));
            System.out.println("Counter: " + counter);



        }
    }
}
